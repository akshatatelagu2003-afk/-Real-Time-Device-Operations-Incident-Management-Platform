import React, { useEffect, useState, useCallback } from 'react';
import { Link } from 'react-router-dom';
import {
  Activity,
  AlertTriangle,
  CheckCircle2,
  Cpu,
  RefreshCw,
  Thermometer,
  WifiOff,
} from 'lucide-react';
import { dashboardApi, incidentsApi, rulesApi } from '../api/client';
import { useLiveData } from '../context/LiveDataContext';
import { DeviceStatusBadge, EventTypeBadge, IncidentStatusBadge, SeverityBadge } from '../components/StatusBadge';
import { formatRelativeTime, formatTemp, formatTimestamp, extractErrorMessage } from '../utils/format';

export default function DashboardPage() {
  const { subscribe, addToast } = useLiveData();
  const [stats, setStats] = useState(null);
  const [tempThreshold, setTempThreshold] = useState(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState('');

  const loadStats = useCallback(async () => {
    try {
      const [statsRes, rulesRes] = await Promise.all([
        dashboardApi.getStats(),
        rulesApi.list().catch(() => ({ data: [] })),
      ]);
      setStats(statsRes.data);
      const thresholds = (rulesRes.data || [])
        .filter((r) => r.enabled && r.ruleType === 'TEMPERATURE_THRESHOLD' && typeof r.thresholdValue === 'number')
        .map((r) => r.thresholdValue);
      setTempThreshold(thresholds.length > 0 ? Math.min(...thresholds) : null);
      setError('');
    } catch (err) {
      setError(extractErrorMessage(err, 'Failed to load dashboard statistics.'));
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => {
    loadStats();
  }, [loadStats]);

  // Refresh dashboard in real time whenever WebSocket delivers updates
  useEffect(() => {
    let debounceTimer = null;
    const unsubscribe = subscribe((msg) => {
      if (['WS_RECONNECTED', 'EVENT_INGESTED', 'DEVICE_UPDATED', 'DEVICE_DELETED', 'INCIDENT_CREATED', 'INCIDENT_UPDATED', 'RULE_UPDATED', 'RULE_DELETED'].includes(msg.type)) {
        clearTimeout(debounceTimer);
        debounceTimer = setTimeout(loadStats, 350);
      }
    });
    return () => {
      clearTimeout(debounceTimer);
      unsubscribe();
    };
  }, [subscribe, loadStats]);

  const handleQuickAck = async (incidentId) => {
    try {
      await incidentsApi.acknowledge(incidentId, 'Quick acknowledged from dashboard');
      addToast('Incident Acknowledged', 'Status updated to ACKNOWLEDGED', 'success');
      loadStats();
    } catch (err) {
      addToast('Action Failed', extractErrorMessage(err), 'error');
    }
  };

  if (loading && !stats) {
    return <div className="card"><div className="card-body">Loading live operations metrics...</div></div>;
  }

  const totalDevices = stats?.totalDevices || 0;
  const pct = (val) => (totalDevices > 0 ? Math.round((val / totalDevices) * 100) : 0);

  return (
    <div>
      <div className="page-header">
        <div>
          <h2>Fleet Operations Overview</h2>
          <p>Real-time telemetry, device health, and active incident monitoring across all facilities.</p>
        </div>
        <div className="btn-group">
          <button className="btn btn-secondary" onClick={loadStats}>
            <RefreshCw size={15} />
            Refresh
          </button>
          <Link to="/simulator" className="btn btn-primary" style={{ textDecoration: 'none' }}>
            Open Device Simulator
          </Link>
        </div>
      </div>

      {error && <div className="form-error">{error}</div>}

      <div className="grid-stats">
        <div className="stat-card">
          <div>
            <div className="stat-label">Total Devices</div>
            <div className="stat-value">{stats?.totalDevices ?? 0}</div>
            <div className="stat-foot">{stats?.enabledRules ?? 0} active alert rules</div>
          </div>
          <div className="stat-icon blue"><Cpu size={21} /></div>
        </div>

        <div className="stat-card">
          <div>
            <div className="stat-label">Online Devices</div>
            <div className="stat-value" style={{ color: '#059669' }}>{stats?.onlineDevices ?? 0}</div>
            <div className="stat-foot">
              {stats?.warningDevices ?? 0} warning • {stats?.errorDevices ?? 0} error
            </div>
          </div>
          <div className="stat-icon green"><CheckCircle2 size={21} /></div>
        </div>

        <div className="stat-card">
          <div>
            <div className="stat-label">Offline Devices</div>
            <div className="stat-value" style={{ color: (stats?.offlineDevices || 0) > 0 ? '#475569' : '#0f172a' }}>
              {stats?.offlineDevices ?? 0}
            </div>
            <div className="stat-foot">Monitored for heartbeat loss</div>
          </div>
          <div className="stat-icon slate"><WifiOff size={21} /></div>
        </div>

        <div className="stat-card">
          <div>
            <div className="stat-label">Active Incidents</div>
            <div className="stat-value" style={{ color: (stats?.activeIncidents || 0) > 0 ? '#dc2626' : '#0f172a' }}>
              {stats?.activeIncidents ?? 0}
            </div>
            <div className="stat-foot">
              {stats?.openIncidents ?? 0} open • {stats?.acknowledgedIncidents ?? 0} acknowledged
            </div>
          </div>
          <div className="stat-icon red"><AlertTriangle size={21} /></div>
        </div>

        <div className="stat-card">
          <div>
            <div className="stat-label">Events Processed</div>
            <div className="stat-value">{stats?.totalEvents ?? 0}</div>
            <div className="stat-foot">
              {stats?.delayedEvents ?? 0} delayed • {stats?.outOfOrderEvents ?? 0} out-of-order
            </div>
          </div>
          <div className="stat-icon amber"><Activity size={21} /></div>
        </div>
      </div>

      <div className="grid-2">
        <div className="card">
          <div className="card-header">
            <div>
              <h3 className="card-title">Device Status Overview</h3>
              <div className="card-subtitle">Live distribution across {totalDevices} registered devices</div>
            </div>
            <Link to="/devices" style={{ fontSize: '0.82rem', color: '#2563eb', fontWeight: 600, textDecoration: 'none' }}>
              Manage Devices →
            </Link>
          </div>
          <div className="card-body">
            <div className="status-bar-list">
              {[
                { key: 'ONLINE', label: 'Online', value: stats?.onlineDevices || 0, fill: 'fill-green' },
                { key: 'WARNING', label: 'Warning (High Temp)', value: stats?.warningDevices || 0, fill: 'fill-amber' },
                { key: 'ERROR', label: 'Error State', value: stats?.errorDevices || 0, fill: 'fill-red' },
                { key: 'OFFLINE', label: 'Offline / Unreachable', value: stats?.offlineDevices || 0, fill: 'fill-slate' },
              ].map((row) => (
                <div className="status-bar-row" key={row.key}>
                  <div className="status-bar-meta">
                    <span>{row.label}</span>
                    <span style={{ color: '#475569' }}>
                      {row.value} ({pct(row.value)}%)
                    </span>
                  </div>
                  <div className="progress-track">
                    <div className={`progress-fill ${row.fill}`} style={{ width: `${pct(row.value)}%` }} />
                  </div>
                </div>
              ))}
            </div>
          </div>
        </div>

        <div className="card">
          <div className="card-header">
            <div>
              <h3 className="card-title">Active Incidents by Severity</h3>
              <div className="card-subtitle">
                {stats?.resolvedIncidents ?? 0} incidents resolved to date
              </div>
            </div>
            <Link to="/incidents" style={{ fontSize: '0.82rem', color: '#2563eb', fontWeight: 600, textDecoration: 'none' }}>
              View Queue →
            </Link>
          </div>
          <div className="card-body">
            <div className="status-bar-list">
              {['CRITICAL', 'HIGH', 'MEDIUM', 'LOW'].map((sev) => {
                const count = stats?.activeIncidentsBySeverity?.[sev] || 0;
                const totalActive = stats?.activeIncidents || 1;
                const width = count > 0 ? Math.max(8, Math.round((count / totalActive) * 100)) : 0;
                const fillMap = {
                  CRITICAL: 'fill-red',
                  HIGH: 'fill-amber',
                  MEDIUM: 'fill-blue',
                  LOW: 'fill-slate',
                };
                return (
                  <div className="status-bar-row" key={sev}>
                    <div className="status-bar-meta">
                      <SeverityBadge severity={sev} />
                      <span style={{ color: '#0f172a' }}>{count} active</span>
                    </div>
                    <div className="progress-track">
                      <div className={`progress-fill ${fillMap[sev]}`} style={{ width: `${width}%` }} />
                    </div>
                  </div>
                );
              })}
            </div>
          </div>
        </div>
      </div>

      <div className="grid-2">
        <div className="card">
          <div className="card-header">
            <div>
              <h3 className="card-title">Recent Incidents</h3>
              <div className="card-subtitle">Latest rule-triggered alerts (deduplicated per device &amp; rule)</div>
            </div>
            <Link to="/incidents" style={{ fontSize: '0.82rem', color: '#2563eb', fontWeight: 600, textDecoration: 'none' }}>
              All Incidents →
            </Link>
          </div>
          <div className="table-wrap">
            {stats?.recentIncidents?.length ? (
              <table>
                <thead>
                  <tr>
                    <th>Device</th>
                    <th>Incident</th>
                    <th>Severity</th>
                    <th>Status</th>
                    <th>Action</th>
                  </tr>
                </thead>
                <tbody>
                  {stats.recentIncidents.map((inc) => (
                    <tr key={inc.id}>
                      <td>
                        <div className="mono" style={{ fontWeight: 600 }}>{inc.deviceId}</div>
                        <div style={{ fontSize: '0.73rem', color: '#64748b' }}>
                          {formatRelativeTime(inc.lastTriggeredAt)}
                        </div>
                      </td>
                      <td>
                        <div style={{ fontWeight: 600, fontSize: '0.84rem' }}>{inc.title}</div>
                        <div style={{ fontSize: '0.74rem', color: '#64748b' }}>
                          {inc.lastTriggerValue} {inc.occurrenceCount > 1 ? `• ×${inc.occurrenceCount}` : ''}
                        </div>
                      </td>
                      <td><SeverityBadge severity={inc.severity} /></td>
                      <td><IncidentStatusBadge status={inc.status} /></td>
                      <td>
                        {inc.status === 'OPEN' ? (
                          <button className="btn btn-warning btn-sm" onClick={() => handleQuickAck(inc.id)}>
                            Ack
                          </button>
                        ) : (
                          <span style={{ fontSize: '0.76rem', color: '#64748b' }}>—</span>
                        )}
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            ) : (
              <div className="empty-state">
                <CheckCircle2 size={28} color="#059669" />
                <h4>No incidents generated yet</h4>
                <p>Trigger a temperature spike or error event from the Simulator to see alerts appear live.</p>
              </div>
            )}
          </div>
        </div>

        <div className="card">
          <div className="card-header">
            <div>
              <h3 className="card-title">Recent Events</h3>
              <div className="card-subtitle">Most recent telemetry ingested into the database</div>
            </div>
            <Link to="/events" style={{ fontSize: '0.82rem', color: '#2563eb', fontWeight: 600, textDecoration: 'none' }}>
              Live Stream →
            </Link>
          </div>
          <div className="table-wrap">
            {stats?.recentEvents?.length ? (
              <table>
                <thead>
                  <tr>
                    <th>Device</th>
                    <th>Type</th>
                    <th>Reading / Payload</th>
                    <th>Time</th>
                  </tr>
                </thead>
                <tbody>
                  {stats.recentEvents.map((evt) => (
                    <tr key={evt.id}>
                      <td className="mono" style={{ fontWeight: 600 }}>{evt.deviceId}</td>
                      <td><EventTypeBadge type={evt.eventType} /></td>
                      <td className="mono payload-cell" style={{ maxWidth: 220 }} title={evt.payload}>
                        {evt.temperature != null ? `${evt.temperature.toFixed(1)}°C` : evt.payload}
                      </td>
                      <td style={{ fontSize: '0.76rem', color: '#64748b', whiteSpace: 'nowrap' }}>
                        {formatRelativeTime(evt.receivedAt)}
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            ) : (
              <div className="empty-state">
                <Activity size={28} color="#2563eb" />
                <h4>Waiting for device events</h4>
                <p>Start the Java Device Simulator to stream live temperature &amp; status events.</p>
              </div>
            )}
          </div>
        </div>
      </div>

      <div className="card">
        <div className="card-header">
          <div>
            <h3 className="card-title">Live Device Fleet</h3>
            <div className="card-subtitle">Current temperature and connection health per endpoint</div>
          </div>
        </div>
        <div className="card-body">
          <div className="grid-devices">
            {(stats?.devices || []).map((dev) => (
              <div className="device-mini-card" key={dev.deviceId}>
                <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center' }}>
                  <span className="mono" style={{ fontWeight: 700, color: '#1d4ed8' }}>{dev.deviceId}</span>
                  <DeviceStatusBadge status={dev.status} />
                </div>
                <div>
                  <div style={{ fontWeight: 700, fontSize: '0.92rem' }}>{dev.deviceName}</div>
                  <div style={{ fontSize: '0.77rem', color: '#64748b' }}>{dev.location}</div>
                </div>
                <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', marginTop: 4, paddingTop: 8, borderTop: '1px solid #f1f5f9' }}>
                  <span style={{ display: 'inline-flex', alignItems: 'center', gap: 5, fontWeight: 700, fontSize: '0.92rem', color: tempThreshold != null && dev.currentTemperature > tempThreshold ? '#dc2626' : '#0f172a' }}>
                    <Thermometer size={15} />
                    {formatTemp(dev.currentTemperature)}
                  </span>
                  <span style={{ fontSize: '0.74rem', color: '#64748b' }} title={formatTimestamp(dev.lastSeen)}>
                    {formatRelativeTime(dev.lastSeen)}
                  </span>
                </div>
              </div>
            ))}
          </div>
        </div>
      </div>
    </div>
  );
}
