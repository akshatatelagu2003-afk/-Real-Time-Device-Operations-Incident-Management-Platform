import React, { useEffect, useState, useCallback, useMemo } from 'react';
import { CheckCircle2, Eye, RefreshCw, Search, ShieldAlert } from 'lucide-react';
import { incidentsApi } from '../api/client';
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
      if (msg.type === 'INCIDENT_CREATED' || msg.type === 'INCIDENT_UPDATED') {
        loadIncidents();
        if (selected && msg.data?.id === selected.id) {
          setSelected(msg.data);
        }
      }
    });
  }, [subscribe, loadIncidents, selected]);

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
