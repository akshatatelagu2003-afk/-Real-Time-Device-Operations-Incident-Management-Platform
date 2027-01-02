import React, { createContext, useContext, useEffect, useRef, useState, useCallback } from 'react';
import { WS_BASE_URL, incidentsApi } from '../api/client';
import { useAuth } from './AuthContext';

const LiveDataContext = createContext(null);

export function LiveDataProvider({ children }) {
  const { token, isAuthenticated } = useAuth();
  const [wsConnected, setWsConnected] = useState(false);
  const [activeIncidentCount, setActiveIncidentCount] = useState(0);
  const [toasts, setToasts] = useState([]);
  const listenersRef = useRef(new Set());
  const socketRef = useRef(null);
  const reconnectTimerRef = useRef(null);

  const addToast = useCallback((title, message, variant = 'info') => {
    const id = `${Date.now()}-${Math.random().toString(36).slice(2, 7)}`;
    setToasts((prev) => [{ id, title, message, variant }, ...prev].slice(0, 5));
    setTimeout(() => {
      setToasts((prev) => prev.filter((t) => t.id !== id));
    }, 5200);
  }, []);

  const dismissToast = useCallback((id) => {
    setToasts((prev) => prev.filter((t) => t.id !== id));
  }, []);

  const subscribe = useCallback((handler) => {
    listenersRef.current.add(handler);
    return () => listenersRef.current.delete(handler);
  }, []);

  const refreshActiveIncidentCount = useCallback(async () => {
    if (!token) return;
    try {
      const [openRes, ackRes] = await Promise.all([
        incidentsApi.list({ status: 'OPEN', limit: 200 }),
        incidentsApi.list({ status: 'ACKNOWLEDGED', limit: 200 }),
      ]);
      setActiveIncidentCount((openRes.data?.length || 0) + (ackRes.data?.length || 0));
    } catch {
      // ignore background badge refresh error
    }
  }, [token]);

  useEffect(() => {
    if (!isAuthenticated || !token) {
      setWsConnected(false);
      setActiveIncidentCount(0);
      return;
    }

    refreshActiveIncidentCount();
    let unmounted = false;
    let hasConnectedOnce = false;

    const connect = () => {
      if (unmounted) return;
      const ws = new WebSocket(`${WS_BASE_URL}?token=${encodeURIComponent(token)}`);
      socketRef.current = ws;

      ws.onopen = () => {
        if (!unmounted) {
          setWsConnected(true);
          if (hasConnectedOnce) {
            refreshActiveIncidentCount();
            listenersRef.current.forEach((fn) => fn({ type: 'WS_RECONNECTED' }));
          }
          hasConnectedOnce = true;
        }
      };

      ws.onmessage = (evt) => {
        try {
          const msg = JSON.parse(evt.data);
          listenersRef.current.forEach((fn) => fn(msg));

          if (msg.type === 'INCIDENT_CREATED' && msg.data) {
            setActiveIncidentCount((c) => c + 1);
            addToast(
              `New ${msg.data.severity} Incident`,
              `${msg.data.deviceId}: ${msg.data.title}`,
              msg.data.severity === 'CRITICAL' || msg.data.severity === 'HIGH' ? 'error' : 'warning'
            );
          } else if (msg.type === 'INCIDENT_UPDATED') {
            refreshActiveIncidentCount();
          }
        } catch {
          // ignore malformed messages
        }
      };

      ws.onclose = () => {
        if (!unmounted) {
          setWsConnected(false);
          reconnectTimerRef.current = setTimeout(connect, 3000);
        }
      };

      ws.onerror = () => {
        ws.close();
      };
    };

    connect();

    const pingInterval = setInterval(() => {
      if (socketRef.current?.readyState === WebSocket.OPEN) {
        socketRef.current.send('PING');
      }
    }, 25000);

    return () => {
      unmounted = true;
      clearInterval(pingInterval);
      clearTimeout(reconnectTimerRef.current);
      if (socketRef.current) {
        socketRef.current.close();
      }
    };
  }, [isAuthenticated, token, addToast, refreshActiveIncidentCount]);

  return (
    <LiveDataContext.Provider
      value={{ wsConnected, subscribe, activeIncidentCount, refreshActiveIncidentCount, toasts, addToast, dismissToast }}
    >
      {children}
    </LiveDataContext.Provider>
  );
}

export function useLiveData() {
  return useContext(LiveDataContext);
}
