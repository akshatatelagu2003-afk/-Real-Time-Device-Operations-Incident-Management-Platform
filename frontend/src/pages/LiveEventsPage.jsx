import React, { useEffect, useState, useCallback, useMemo, useRef } from 'react';
import { Pause, Play, Radio, RefreshCw } from 'lucide-react';
import { eventsApi } from '../api/client';
import { useLiveData } from '../context/LiveDataContext';
import { EventTypeBadge } from '../components/StatusBadge';
import { extractErrorMessage, formatTimestamp } from '../utils/format';

export default function LiveEventsPage() {
  const { subscribe, wsConnected, addToast } = useLiveData();
  const [events, setEvents] = useState([]);
  const [loading, setLoading] = useState(true);
  const [paused, setPaused] = useState(false);
  const [bufferedCount, setBufferedCount] = useState(0);
  const pendingRef = useRef([]);
  const [typeFilter, setTypeFilter] = useState('ALL');
  const [deviceFilter, setDeviceFilter] = useState('');
  const [flagFilter, setFlagFilter] = useState('ALL');
  const [liveCount, setLiveCount] = useState(0);

  const loadInitial = useCallback(async () => {
    try {
      const res = await eventsApi.list({ limit: 80 });
      setEvents(res.data || []);
    } catch (err) {
      addToast('Load Failed', extractErrorMessage(err), 'error');
    } finally {
      setLoading(false);
    }
  }, [addToast]);

  useEffect(() => {
    loadInitial();
  }, [loadInitial]);

  useEffect(() => {
    return subscribe((msg) => {
      if (msg.type === 'WS_RECONNECTED') {
        loadInitial();
      } else if (msg.type === 'EVENT_INGESTED' && msg.data) {
        if (paused) {
          if (!pendingRef.current.some((e) => e.eventId === msg.data.eventId)) {
            pendingRef.current = [msg.data, ...pendingRef.current].slice(0, 200);
            setBufferedCount(pendingRef.current.length);
          }
        } else {
          setLiveCount((c) => c + 1);
          setEvents((prev) => {
            if (prev.some((e) => e.eventId === msg.data.eventId)) return prev;
            return [msg.data, ...prev].slice(0, 150);
          });
        }
      }
    });
  }, [subscribe, paused, loadInitial]);

  const togglePause = () => {
    if (paused) {
      const queued = pendingRef.current;
      pendingRef.current = [];
      setBufferedCount(0);
      if (queued.length > 0) {
        setLiveCount((c) => c + queued.length);
        setEvents((prev) => {
          const existingIds = new Set(prev.map((e) => e.eventId));
          const fresh = queued.filter((e) => !existingIds.has(e.eventId));
          return [...fresh, ...prev].slice(0, 150);
        });
      }
      setPaused(false);
    } else {
      setPaused(true);
    }
  };

  const filtered = useMemo(() => {
    const devQ = deviceFilter.trim().toLowerCase();
    return events.filter((e) => {
      if (typeFilter !== 'ALL' && e.eventType !== typeFilter) return false;
      if (devQ && !e.deviceId.toLowerCase().includes(devQ)) return false;
      if (flagFilter === 'DELAYED' && !e.delayed) return false;
      if (flagFilter === 'OUT_OF_ORDER' && !e.outOfOrder) return false;
      return true;
    });
  }, [events, typeFilter, deviceFilter, flagFilter]);

  return (
    <div>
      <div className="page-header">
        <div>
          <h2>Live Events Stream</h2>
          <p>Real-time device telemetry pushed directly over Spring WebSocket without page refresh.</p>
        </div>
        <div className="btn-group">
          <button className={`btn ${paused ? 'btn-primary' : 'btn-warning'}`} onClick={togglePause}>
            {paused ? <Play size={15} /> : <Pause size={15} />}
            {paused ? `Resume Stream${bufferedCount > 0 ? ` (${bufferedCount} buffered)` : ''}` : 'Pause Stream'}
          </button>
          <button className="btn btn-secondary" onClick={loadInitial}>
            <RefreshCw size={15} />
            Reload History
          </button>
        </div>
      </div>

      <div className="info-banner">
        <div style={{ display: 'flex', alignItems: 'center', gap: 10 }}>
          <Radio size={17} />
          <span>
            WebSocket status: <strong>{wsConnected ? 'Connected' : 'Reconnecting'}</strong>
            {' '}• Stream: <strong>{paused ? 'Paused' : 'Live'}</strong>
            {' '}• New events received this session: <strong>{liveCount}</strong>
          </span>
        </div>
        <span style={{ fontSize: '0.78rem' }}>Keeping latest 150 events in view</span>
      </div>

      <div className="card">
        <div className="toolbar">
          <input
            className="input"
            placeholder="Filter by Device ID (e.g. DEV-101)"
            value={deviceFilter}
            onChange={(e) => setDeviceFilter(e.target.value)}
            style={{ minWidth: 220 }}
          />
          <select className="select" value={typeFilter} onChange={(e) => setTypeFilter(e.target.value)}>
            <option value="ALL">All Event Types</option>
            <option value="TEMPERATURE">TEMPERATURE</option>
            <option value="STATUS">STATUS</option>
            <option value="HEARTBEAT">HEARTBEAT</option>
            <option value="ERROR">ERROR</option>
          </select>
          <select className="select" value={flagFilter} onChange={(e) => setFlagFilter(e.target.value)}>
            <option value="ALL">All Flags</option>
            <option value="DELAYED">Delayed Only</option>
            <option value="OUT_OF_ORDER">Out-of-Order Only</option>
          </select>
          <span style={{ marginLeft: 'auto', fontSize: '0.82rem', color: '#64748b' }}>
            {filtered.length} event{filtered.length === 1 ? '' : 's'}
          </span>
        </div>

        <div className="table-wrap">
          {loading ? (
            <div className="card-body">Connecting to live stream...</div>
          ) : filtered.length === 0 ? (
            <div className="empty-state">
              <Radio size={28} color="#2563eb" />
              <h4>No events yet</h4>
              <p>Start the Java Device Simulator to stream live events into this table.</p>
            </div>
          ) : (
            <table>
              <thead>
                <tr>
                  <th>Event ID</th>
                  <th>Device ID</th>
                  <th>Event Type</th>
                  <th>Timestamp</th>
                  <th>Flags</th>
                  <th>Payload</th>
                </tr>
              </thead>
              <tbody>
                {filtered.map((evt) => (
                  <tr key={evt.eventId}>
                    <td className="mono" style={{ fontWeight: 600 }}>{evt.eventId}</td>
                    <td className="mono" style={{ fontWeight: 700, color: '#1d4ed8' }}>{evt.deviceId}</td>
                    <td><EventTypeBadge type={evt.eventType} /></td>
                    <td style={{ fontSize: '0.78rem', whiteSpace: 'nowrap' }}>
                      <div>{formatTimestamp(evt.eventTimestamp)}</div>
                      {evt.delayMs > 1000 && (
                        <div style={{ color: '#b45309', fontSize: '0.7rem' }}>
                          Delay: {(evt.delayMs / 1000).toFixed(1)}s
                        </div>
                      )}
                    </td>
                    <td>
                      <div style={{ display: 'flex', gap: 5, flexWrap: 'wrap' }}>
                        {evt.delayed && <span className="badge badge-outline-amber">DELAYED</span>}
                        {evt.outOfOrder && <span className="badge badge-outline-blue">OUT-OF-ORDER</span>}
                        {!evt.delayed && !evt.outOfOrder && (
                          <span style={{ fontSize: '0.75rem', color: '#94a3b8' }}>On-time</span>
                        )}
                      </div>
                    </td>
                    <td className="mono payload-cell" title={evt.payload}>
                      {evt.payload}
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          )}
        </div>
      </div>
    </div>
  );
}
