import axios from 'axios';

export const API_BASE_URL = (import.meta.env.VITE_API_URL || 'http://localhost:8080').trim().replace(/\/+$/, '');
export const SIMULATOR_URL = (import.meta.env.VITE_SIMULATOR_URL || 'http://localhost:8090').trim().replace(/\/+$/, '');

export const WS_BASE_URL = API_BASE_URL.replace(/^http/, 'ws') + '/ws/live';

const api = axios.create({
  baseURL: API_BASE_URL,
  headers: {
    'Content-Type': 'application/json',
  },
  timeout: 65000,
});

api.interceptors.request.use((config) => {
  const token = localStorage.getItem('deviceops_token');
  if (token) {
    config.headers.Authorization = `Bearer ${token}`;
  }
  return config;
});

api.interceptors.response.use(
  (response) => response,
  (error) => {
    if (error.response?.status === 401) {
      const isAuthRoute = error.config?.url?.includes('/api/auth/login');
      if (!isAuthRoute) {
        localStorage.removeItem('deviceops_token');
        localStorage.removeItem('deviceops_user');
        if (window.location.hash !== '#/login') {
          window.location.hash = '#/login';
        }
      }
    }
    return Promise.reject(error);
  }
);

export const authApi = {
  login: (credentials) => api.post('/api/auth/login', credentials),
  register: (payload) => api.post('/api/auth/register', payload),
  me: () => api.get('/api/auth/me'),
};

export const dashboardApi = {
  getStats: () => api.get('/api/dashboard/stats'),
  getHealth: () => api.get('/api/health'),
};

export const devicesApi = {
  list: () => api.get('/api/devices'),
  get: (deviceId) => api.get(`/api/devices/${encodeURIComponent(deviceId)}`),
  getEvents: (deviceId, limit = 20) =>
    api.get(`/api/devices/${encodeURIComponent(deviceId)}/events`, { params: { limit } }),
  create: (data) => api.post('/api/devices', data),
  update: (deviceId, data) => api.put(`/api/devices/${encodeURIComponent(deviceId)}`, data),
  remove: (deviceId) => api.delete(`/api/devices/${encodeURIComponent(deviceId)}`),
};

export const eventsApi = {
  list: (params) => api.get('/api/events', { params }),
  get: (eventId) => api.get(`/api/events/${encodeURIComponent(eventId)}`),
  ingest: (event, apiKey) =>
    api.post('/api/events', event, apiKey ? { headers: { 'X-Device-API-Key': apiKey } } : undefined),
};

export const incidentsApi = {
  list: (params) => api.get('/api/incidents', { params }),
  get: (id) => api.get(`/api/incidents/${id}`),
  events: (id) => api.get(`/api/incidents/${id}/events`),
  acknowledge: (id, notes) => api.post(`/api/incidents/${id}/acknowledge`, { notes }),
  resolve: (id, notes) => api.post(`/api/incidents/${id}/resolve`, { notes }),
};

export const rulesApi = {
  list: () => api.get('/api/rules'),
  evaluations: (params) => api.get('/api/rules/evaluations', { params }),
  create: (data) => api.post('/api/rules', data),
  update: (id, data) => api.put(`/api/rules/${id}`, data),
  toggle: (id, enabled) => api.patch(`/api/rules/${id}/toggle`, { enabled }),
  remove: (id) => api.delete(`/api/rules/${id}`),
};

export const notificationsApi = {
  list: () => api.get('/api/notifications'),
  byIncident: (incidentId) => api.get(`/api/notifications/incident/${incidentId}`),
  retry: (id) => api.post(`/api/notifications/${id}/retry`),
  retryFailed: () => api.post('/api/notifications/retry-failed'),
  simulateOutage: (enabled) => api.post('/api/notifications/simulate-outage', { enabled }),
};

const simClient = axios.create({
  baseURL: SIMULATOR_URL,
  timeout: 45000,
});

export const simulatorApi = {
  status: () => simClient.get('/status'),
  sync: () => simClient.post('/sync'),
  startAll: () => simClient.post('/start-all'),
  stopAll: () => simClient.post('/stop-all'),
  toggleAnomalies: () => simClient.post('/anomalies/toggle'),
  addDevice: (data) => simClient.post('/devices', data),
  removeDevice: (deviceId) => simClient.delete(`/devices/${encodeURIComponent(deviceId)}`),
  deviceAction: (deviceId, action) =>
    simClient.post(`/devices/${encodeURIComponent(deviceId)}/${encodeURIComponent(action)}`),
};

export default api;
