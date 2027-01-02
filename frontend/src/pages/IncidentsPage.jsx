import React, { useEffect, useState, useCallback, useMemo } from 'react';
import { CheckCircle2, Eye, RefreshCw, Search, ShieldAlert } from 'lucide-react';
import { eventsApi, incidentsApi, notificationsApi } from '../api/client';
import { useLiveData } from '../context/LiveDataContext';
import { IncidentStatusBadge, SeverityBadge } from '../components/StatusBadge';
import Modal from '../components/Modal';
import { extractErrorMessage, formatTimestamp } from '../utils/format';

export default function IncidentsPage() {
  const { subscribe, addToast, refreshActiveIncidentCount } = useLiveData();
  const [incidents, setIncidents] = useState([]);
  const [loading, setLoading] = useState(true);
  const [statusFilter, setStatusFilter] = useState('ALL');
  const [severityFilter, setSeverityFilter] = useState('ALL');
  const [search, setSearch] = useState('');

  const [selected, setSelected] = useState(null);
  const [triggerEvent, setTriggerEvent] = useState(null);
  const [linkedEvents, setLinkedEvents] = useState([]);
  const [deliveries, setDeliveries] = useState([]);
  const [notes, setNotes] = useState('');
  const [acting, setActing] = useState(false);

  const loadIncidents = useCallback(async () => {
    try {
      const params = { limit: 150 };
      if (statusFilter !== 'ALL') params.status = statusFilter;
      if (severityFilter !== 'ALL') params.severity = severityFilter;
      const res = await incidentsApi.list(params);
      setIncidents(res.data || []);
    } catch (err) {
      addToast('Load Failed', extractErrorMessage(err), 'error');
    } finally {
      setLoading(false);
    }
  }, [statusFilter, severityFilter, addToast]);

  useEffect(() => {
    loadIncidents();
  }, [loadIncidents]);

  useEffect(() => {
    return subscribe((msg) => {
      if (msg.type === 'WS_RECONNECTED') {
        loadIncidents();
      } else if (msg.type === 'INCIDENT_CREATED' || msg.type === 'INCIDENT_UPDATED') {
        loadIncidents();
        if (selected && msg.data?.id === selected.id) {
          setSelected(msg.data);
        }
      } else if (msg.type === 'NOTIFICATION_UPDATED' && selected) {
        notificationsApi.byIncident(selected.id).then((res) => setDeliveries(res.data || [])).catch(() => {});
      }
    });
  }, [subscribe, loadIncidents, selected]);

  useEffect(() => {
    if (!selected) {
      setTriggerEvent(null);
      setLinkedEvents([]);
      setDeliveries([]);
      return;
    }
    if (selected.triggerEventId) {
      eventsApi.get(selected.triggerEventId).then((res) => setTriggerEvent(res.data)).catch(() => setTriggerEvent(null));
    } else {
      setTriggerEvent(null);
    }
    incidentsApi.events(selected.id).then((res) => setLinkedEvents(res.data || [])).catch(() => setLinkedEvents([]));
    notificationsApi.byIncident(selected.id).then((res) => setDeliveries(res.data || [])).catch(() => setDeliveries([]));
  }, [selected]);

  const handleRetryNotification = async (deliveryId) => {
    try {
      const res = await notificationsApi.retry(deliveryId);
      setDeliveries((prev) => prev.map((d) => (d.id === deliveryId ? res.data : d)));
      addToast('Notification Retry', `Status: ${res.data.status}`, res.data.status === 'DELIVERED' ? 'success' : 'error');
    } catch (err) {
      addToast('Retry Failed', extractErrorMessage(err), 'error');
    }
  };

  const filtered = useMemo(() => {
    const q = search.trim().toLowerCase();
    if (!q) return incidents;
    return incidents.filter(
      (i) =>
        i.incidentCode?.toLowerCase().includes(q) ||
        i.deviceId?.toLowerCase().includes(q) ||
        i.title?.toLowerCase().includes(q) ||
        i.description?.toLowerCase().includes(q) ||
        i.incidentType?.toLowerCase().includes(q)
    );
  }, [incidents, search]);

  const handleAcknowledge = async (incident, customNotes) => {
    setActing(true);
    try {
      const res = await incidentsApi.acknowledge(incident.id, customNotes || '');
      addToast('Incident Acknowledged', `${incident.incidentCode} marked ACKNOWLEDGED`, 'success');
      if (selected?.id === incident.id) setSelected(res.data);
      setNotes('');
      await Promise.all([loadIncidents(), refreshActiveIncidentCount()]);
    } catch (err) {
      addToast('Action Failed', extractErrorMessage(err), 'error');
    } finally {
      setActing(false);
    }
  };

  const handleResolve = async (incident, customNotes) => {
    setActing(true);
    try {
      const res = await incidentsApi.resolve(incident.id, customNotes || '');
      addToast('Incident Resolved', `${incident.incidentCode} marked RESOLVED`, 'success');
      if (selected?.id === incident.id) setSelected(res.data);
      setNotes('');
      await Promise.all([loadIncidents(), refreshActiveIncidentCount()]);
    } catch (err) {
      addToast('Action Failed', extractErrorMessage(err), 'error');
    } finally {
      setActing(false);
    }
  };

  return (
    <div>
      <div className="page-header">
        <div>
          <h2>Incident Management</h2>
          <p>Inspect automatically generated alerts, acknowledge ownership, and resolve incidents.</p>
        </div>
        <button className="btn btn-secondary" onClick={loadIncidents}>
          <RefreshCw size={15} />
          Refresh
        </button>
      </div>

      <div className="card">
        <div className="toolbar">
          <div className="search-box">
            <Search size={16} />
            <input
              className="input"
              placeholder="Search code, device ID, description..."
              value={search}
              onChange={(e) => setSearch(e.target.value)}
            />
          </div>

          <select className="select" value={statusFilter} onChange={(e) => setStatusFilter(e.target.value)}>
            <option value="ALL">All Statuses</option>
            <option value="OPEN">OPEN</option>
            <option value="ACKNOWLEDGED">ACKNOWLEDGED</option>
            <option value="RESOLVED">RESOLVED</option>
          </select>

          <select className="select" value={severityFilter} onChange={(e) => setSeverityFilter(e.target.value)}>
            <option value="ALL">All Severities</option>
            <option value="CRITICAL">CRITICAL</option>
            <option value="HIGH">HIGH</option>
            <option value="MEDIUM">MEDIUM</option>
            <option value="LOW">LOW</option>
          </select>

          <span style={{ marginLeft: 'auto', fontSize: '0.82rem', color: '#64748b' }}>
            {filtered.length} incident{filtered.length === 1 ? '' : 's'}
          </span>
        </div>

        <div className="table-wrap">
          {loading ? (
            <div className="card-body">Loading incidents...</div>
          ) : filtered.length === 0 ? (
            <div className="empty-state">
              <CheckCircle2 size={30} color="#059669" />
              <h4>No incidents match your filter</h4>
              <p>All clear! Active rule violations will appear here automatically in real time.</p>
            </div>
          ) : (
            <table>
              <thead>
                <tr>
                  <th>Incident ID</th>
                  <th>Device ID</th>
                  <th>Incident Type</th>
                  <th>Description</th>
                  <th>Severity</th>
                  <th>Created At</th>
                  <th>Status</th>
                  <th>Actions</th>
                </tr>
              </thead>
              <tbody>
                {filtered.map((inc) => (
                  <tr key={inc.id}>
                    <td>
                      <div className="mono" style={{ fontWeight: 700 }}>{inc.incidentCode}</div>
                      {inc.occurrenceCount > 1 && (
                        <span className="badge badge-outline-blue" style={{ marginTop: 3 }}>
                          ×{inc.occurrenceCount} events
                        </span>
                      )}
                    </td>
                    <td className="mono" style={{ fontWeight: 600, color: '#1d4ed8' }}>{inc.deviceId}</td>
                    <td>
                      <span className="mono" style={{ fontSize: '0.78rem' }}>{inc.incidentType}</span>
                    </td>
                    <td style={{ maxWidth: 290 }}>
                      <div style={{ fontWeight: 600, fontSize: '0.84rem' }}>{inc.title}</div>
                      <div style={{ fontSize: '0.76rem', color: '#64748b', marginTop: 2 }}>{inc.description}</div>
                    </td>
                    <td><SeverityBadge severity={inc.severity} /></td>
                    <td style={{ fontSize: '0.78rem', whiteSpace: 'nowrap' }}>{formatTimestamp(inc.createdAt)}</td>
                    <td><IncidentStatusBadge status={inc.status} /></td>
                    <td>
                      <div className="btn-group">
                        <button
                          className="btn btn-secondary btn-sm"
                          onClick={() => { setSelected(inc); setNotes(inc.resolutionNotes || ''); }}
                        >
                          <Eye size={14} /> Details
                        </button>
                        {inc.status === 'OPEN' && (
                          <button
                            className="btn btn-warning btn-sm"
                            onClick={() => handleAcknowledge(inc)}
                            disabled={acting}
                          >
                            Acknowledge
                          </button>
                        )}
                        {inc.status !== 'RESOLVED' && (
                          <button
                            className="btn btn-success btn-sm"
                            onClick={() => handleResolve(inc)}
                            disabled={acting}
                          >
                            Resolve
                          </button>
                        )}
                      </div>
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          )}
        </div>
      </div>

      {selected && (
        <Modal
          title={`Incident ${selected.incidentCode}`}
          wide
          onClose={() => setSelected(null)}
          footer={
            <>
              <button className="btn btn-secondary" onClick={() => setSelected(null)}>Close</button>
              {selected.status === 'OPEN' && (
                <button
                  className="btn btn-warning"
                  disabled={acting}
                  onClick={() => handleAcknowledge(selected, notes)}
                >
                  Acknowledge
                </button>
              )}
              {selected.status !== 'RESOLVED' && (
                <button
                  className="btn btn-success"
                  disabled={acting}
                  onClick={() => handleResolve(selected, notes)}
                >
                  Mark Resolved
                </button>
              )}
            </>
          }
        >
          <div style={{ display: 'flex', alignItems: 'center', gap: 10, marginBottom: 14 }}>
            <ShieldAlert size={20} color="#dc2626" />
            <div style={{ fontWeight: 700, fontSize: '1.02rem', flex: 1 }}>{selected.title}</div>
            <SeverityBadge severity={selected.severity} />
            <IncidentStatusBadge status={selected.status} />
          </div>

          <p style={{ marginTop: 0, color: '#334155', fontSize: '0.88rem', lineHeight: 1.55 }}>
            {selected.description}
          </p>

          <div className="detail-grid">
            <div className="detail-item">
              <div className="detail-label">Device</div>
              <div className="detail-value">{selected.deviceId} — {selected.deviceName}</div>
            </div>
            <div className="detail-item">
              <div className="detail-label">Rule Matched</div>
              <div className="detail-value">{selected.ruleName}</div>
            </div>
            <div className="detail-item">
              <div className="detail-label">Deduplicated Occurrences</div>
              <div className="detail-value">{selected.occurrenceCount} (latest: {selected.lastTriggerValue || '—'})</div>
            </div>
            <div className="detail-item">
              <div className="detail-label">Trigger Event ID</div>
              <div className="detail-value mono">{selected.triggerEventId || 'Health Monitor'}</div>
            </div>
            <div className="detail-item">
              <div className="detail-label">Created At</div>
              <div className="detail-value">{formatTimestamp(selected.createdAt)}</div>
            </div>
            <div className="detail-item">
              <div className="detail-label">Last Triggered</div>
              <div className="detail-value">{formatTimestamp(selected.lastTriggeredAt)}</div>
            </div>
            <div className="detail-item">
              <div className="detail-label">Acknowledged By</div>
              <div className="detail-value">
                {selected.acknowledgedBy ? `${selected.acknowledgedBy} (${formatTimestamp(selected.acknowledgedAt)})` : '—'}
              </div>
            </div>
            <div className="detail-item">
              <div className="detail-label">Resolved By</div>
              <div className="detail-value">
                {selected.resolvedBy ? `${selected.resolvedBy} (${formatTimestamp(selected.resolvedAt)})` : '—'}
              </div>
            </div>
          </div>

          {triggerEvent && (
            <div className="detail-item" style={{ marginBottom: 14 }}>
              <div className="detail-label">
                Associated Trigger Event ({triggerEvent.eventType})
                {triggerEvent.delayed ? ' • DELAYED' : ''}
                {triggerEvent.outOfOrder ? ' • OUT-OF-ORDER' : ''}
              </div>
              <div style={{ fontSize: '0.78rem', color: '#475569', marginBottom: 6 }}>
                Event Time: {formatTimestamp(triggerEvent.eventTimestamp)} • Ingested: {formatTimestamp(triggerEvent.receivedAt)}
              </div>
              <pre className="code-box" style={{ margin: 0, fontSize: '0.76rem', padding: '8px 10px' }}>
                {triggerEvent.payload}
              </pre>
            </div>
          )}

          {linkedEvents.length > 0 && (
            <div className="detail-item" style={{ marginBottom: 14 }}>
              <div className="detail-label">All Associated Events ({linkedEvents.length})</div>
              <div className="table-wrap" style={{ marginTop: 6, maxHeight: 160, overflowY: 'auto' }}>
                <table>
                  <thead>
                    <tr>
                      <th>Event ID</th>
                      <th>Type</th>
                      <th>Trigger Value</th>
                      <th>Event Time</th>
                    </tr>
                  </thead>
                  <tbody>
                    {linkedEvents.map((le) => (
                      <tr key={le.id}>
                        <td className="mono" style={{ fontSize: '0.75rem' }}>{le.eventId}</td>
                        <td>{le.eventType || '—'}</td>
                        <td>{le.triggerValue || '—'}</td>
                        <td style={{ fontSize: '0.76rem' }}>{formatTimestamp(le.eventTimestamp || le.linkedAt)}</td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
            </div>
          )}

          {deliveries.length > 0 && (
            <div className="detail-item" style={{ marginBottom: 14 }}>
              <div className="detail-label">Operator Notifications</div>
              <div style={{ display: 'flex', flexDirection: 'column', gap: 6, marginTop: 6 }}>
                {deliveries.map((d) => (
                  <div
                    key={d.id}
                    style={{
                      display: 'flex',
                      justifyContent: 'space-between',
                      alignItems: 'center',
                      gap: 10,
                      padding: '6px 10px',
                      borderRadius: 6,
                      background: d.status === 'FAILED' ? '#fef2f2' : '#f0fdf4',
                      border: `1px solid ${d.status === 'FAILED' ? '#fecaca' : '#bbf7d0'}`,
                      fontSize: '0.8rem',
                    }}
                  >
                    <div>
                      <strong>{d.channel}</strong> → <span className="mono">{d.recipient}</span>{' '}
                      <span className={`badge ${d.status === 'FAILED' ? 'badge-red' : 'badge-green'}`}>
                        {d.status} (attempts: {d.attemptCount})
                      </span>
                      {d.errorMessage && (
                        <div style={{ color: '#b91c1c', fontSize: '0.75rem', marginTop: 2 }}>{d.errorMessage}</div>
                      )}
                    </div>
                    {d.status === 'FAILED' && (
                      <button
                        className="btn btn-secondary btn-sm"
                        onClick={() => handleRetryNotification(d.id)}
                      >
                        Retry
                      </button>
                    )}
                  </div>
                ))}
              </div>
            </div>
          )}

          {selected.status !== 'RESOLVED' ? (
            <div className="form-group" style={{ marginBottom: 0 }}>
              <label className="form-label">Operator / Resolution Notes</label>
              <textarea
                className="textarea"
                value={notes}
                onChange={(e) => setNotes(e.target.value)}
                placeholder="Document root cause, dispatched technician, or corrective action taken..."
              />
            </div>
          ) : selected.resolutionNotes ? (
            <div className="detail-item">
              <div className="detail-label">Resolution Notes</div>
              <div className="detail-value" style={{ fontWeight: 500 }}>{selected.resolutionNotes}</div>
            </div>
          ) : null}
        </Modal>
      )}
    </div>
  );
}
