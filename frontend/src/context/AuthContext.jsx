import React, { createContext, useContext, useState, useEffect, useCallback } from 'react';
import { authApi } from '../api/client';

const AuthContext = createContext(null);

export function AuthProvider({ children }) {
  const [token, setToken] = useState(() => localStorage.getItem('deviceops_token'));
  const [user, setUser] = useState(() => {
    try {
      const saved = localStorage.getItem('deviceops_user');
      return saved ? JSON.parse(saved) : null;
    } catch {
      return null;
    }
  });
  const [loading, setLoading] = useState(!!token);

  useEffect(() => {
    if (!token) {
      setLoading(false);
      return;
    }
    let cancelled = false;
    authApi
      .me()
      .then((res) => {
        if (!cancelled) {
          setUser(res.data);
          localStorage.setItem('deviceops_user', JSON.stringify(res.data));
        }
      })
      .catch(() => {
        if (!cancelled) {
          localStorage.removeItem('deviceops_token');
          localStorage.removeItem('deviceops_user');
          setToken(null);
          setUser(null);
        }
      })
      .finally(() => {
        if (!cancelled) setLoading(false);
      });
    return () => {
      cancelled = true;
    };
  }, [token]);

  const login = useCallback(async (username, password) => {
    const res = await authApi.login({ username, password });
    const { token: jwt, user: userData } = res.data;
    localStorage.setItem('deviceops_token', jwt);
    localStorage.setItem('deviceops_user', JSON.stringify(userData));
    setToken(jwt);
    setUser(userData);
    return userData;
  }, []);

  const register = useCallback(async (payload) => {
    const res = await authApi.register(payload);
    const { token: jwt, user: userData } = res.data;
    localStorage.setItem('deviceops_token', jwt);
    localStorage.setItem('deviceops_user', JSON.stringify(userData));
    setToken(jwt);
    setUser(userData);
    return userData;
  }, []);

  const logout = useCallback(() => {
    localStorage.removeItem('deviceops_token');
    localStorage.removeItem('deviceops_user');
    setToken(null);
    setUser(null);
  }, []);

  return (
    <AuthContext.Provider value={{ token, user, loading, isAuthenticated: !!token && !!user, login, register, logout }}>
      {children}
    </AuthContext.Provider>
  );
}

export function useAuth() {
  return useContext(AuthContext);
}
