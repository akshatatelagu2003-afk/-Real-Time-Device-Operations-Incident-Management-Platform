import React, { useEffect, useState, useCallback } from 'react';
import { BellOff, BellRing, Pencil, Plus, RefreshCw, SlidersHorizontal, Trash2 } from 'lucide-react';
import { notificationsApi, rulesApi } from '../api/client';
import { useLiveData } from '../context/LiveDataContext';
import { SeverityBadge } from '../components/StatusBadge';
import Modal from '../components/Modal';
import { extractErrorMessage, operatorToLabel } from '../utils/format';

const EMPTY_RULE = {
  name: '',
  description: '',
  ruleType: 'TEMPERATURE_THRESHOLD',
  operator: 'GT',
  thresholdValue: 80,
  conditionValue: '',
  severity: 'HIGH',
  enabled: true,
};

function describeCondition(rule) {
  if (rule.ruleType === 'TEMPERATURE_THRESHOLD') {
    return `Temperature ${operatorToLabel(rule.operator)} ${rule.thresholdValue}°C`;
  }
  if (rule.ruleType === 'OFFLINE_DURATION') {
    return `Offline ${operatorToLabel(rule.operator)} ${rule.thresholdValue} minutes`;
  }
  if (rule.ruleType === 'ERROR_EVENT') {
    return rule.conditionValue
      ? `ERROR event containing "${rule.conditionValue}"`
      : 'Any ERROR event reported';
  }
  if (rule.ruleType === 'EVENT_TYPE') {
    return rule.conditionValue
      ? `Event type "${rule.conditionValue}"`
      : 'Any event type reported';
  }
  return rule.ruleType;
}

export default function RulesPage() {
  const { subscribe, addToast } = useLiveData();
  const [rules, setRules] = useState([]);
  const [evaluations, setEvaluations] = useState([]);
  const [simulateOutage, setSimulateOutage] = useState(false);
  const [loading, setLoading] = useState(true);

  const [modalOpen, setModalOpen] = useState(false);
  const [editing, setEditing] = useState(null);
  const [form, setForm] = useState(EMPTY_RULE);
  const [formError, setFormError] = useState('');
  const [saving, setSaving] = useState(false);

  const loadRules = useCallback(async () => {
    try {
      const [rulesRes, evalRes, notifRes] = await Promise.allSettled([
        rulesApi.list(),
        rulesApi.evaluations({ limit: 30 }),
        notificationsApi.list(),
      ]);
      if (rulesRes.status === 'fulfilled') {
        setRules(rulesRes.value.data || []);
      } else {
        addToast('Load Failed', extractErrorMessage(rulesRes.reason), 'error');
      }
      if (evalRes.status === 'fulfilled') {
        setEvaluations(evalRes.value.data || []);
      }
      if (notifRes.status === 'fulfilled') {
        setSimulateOutage(Boolean(notifRes.value.data?.simulateOutage));
      }
    } finally {
      setLoading(false);
    }
  }, [addToast]);

  const handleToggleOutage = async () => {
    try {
      const res = await notificationsApi.simulateOutage(!simulateOutage);
      setSimulateOutage(Boolean(res.data?.simulateOutage));
      addToast(
        'Notification Service',
        res.data?.simulateOutage ? 'Simulated external notification outage ENABLED' : 'Notification service RESTORED',
        res.data?.simulateOutage ? 'warning' : 'success'
      );
    } catch (err) {
      addToast('Action Failed', extractErrorMessage(err), 'error');
    }
  };

  const handleRetryFailed = async () => {
    try {
      const res = await notificationsApi.retryFailed();
      addToast('Notifications Retried', `${res.data?.succeeded ?? 0} failed delivery(ies) succeeded`, 'info');
    } catch (err) {
      addToast('Retry Failed', extractErrorMessage(err), 'error');
    }
  };

  useEffect(() => {
    loadRules();
  }, [loadRules]);

  useEffect(() => {
    let timer = null;
    return subscribe((msg) => {
      if (['RULE_UPDATED', 'RULE_DELETED', 'WS_RECONNECTED'].includes(msg.type)) {
        loadRules();
      } else if (['EVENT_INGESTED', 'INCIDENT_CREATED', 'INCIDENT_UPDATED'].includes(msg.type)) {
        clearTimeout(timer);
        timer = setTimeout(() => {
          rulesApi.evaluations({ limit: 30 }).then((res) => setEvaluations(res.data || [])).catch(() => {});
        }, 500);
      }
    });
  }, [subscribe, loadRules]);

  const openCreate = () => {
    setEditing(null);
    setForm(EMPTY_RULE);
    setFormError('');
    setModalOpen(true);
  };

  const openEdit = (rule) => {
    setEditing(rule);
    setForm({
      name: rule.name,
      description: rule.description || '',
      ruleType: rule.ruleType,
      operator: rule.operator || 'GT',
      thresholdValue: rule.thresholdValue ?? '',
      conditionValue: rule.conditionValue || '',
      severity: rule.severity,
      enabled: rule.enabled,
    });
    setFormError('');
    setModalOpen(true);
  };

  const handleToggle = async (rule) => {
    try {
      await rulesApi.toggle(rule.id, !rule.enabled);
      setRules((prev) => prev.map((r) => (r.id === rule.id ? { ...r, enabled: !r.enabled } : r)));
      addToast('Rule Updated', `"${rule.name}" ${!rule.enabled ? 'enabled' : 'disabled'}`, 'info');
    } catch (err) {
      addToast('Update Failed', extractErrorMessage(err), 'error');
    }
  };

  const handleSave = async (e) => {
    e.preventDefault();
    setFormError('');
    setSaving(true);
    try {
      const payload = {
        name: form.name,
        description: form.description,
        ruleType: form.ruleType,
        operator: form.operator,
        thresholdValue:
          form.ruleType === 'ERROR_EVENT' || form.ruleType === 'EVENT_TYPE' ? null : Number(form.thresholdValue),
        conditionValue:
          form.ruleType === 'ERROR_EVENT' || form.ruleType === 'EVENT_TYPE' ? form.conditionValue : null,
        severity: form.severity,
        enabled: form.enabled,
      };
      if (editing) {
        await rulesApi.update(editing.id, payload);
        addToast('Rule Updated', `"${form.name}" saved`, 'success');
      } else {
        await rulesApi.create(payload);
        addToast('Rule Created', `"${form.name}" added to rule engine`, 'success');
      }
      setModalOpen(false);
      loadRules();
    } catch (err) {
      setFormError(extractErrorMessage(err));
    } finally {
      setSaving(false);
    }
  };

  const handleDelete = async (rule) => {
    if (!window.confirm(`Delete rule "${rule.name}"?`)) return;
    try {
      await rulesApi.remove(rule.id);
      addToast('Rule Deleted', `"${rule.name}" removed`, 'info');
      loadRules();
    } catch (err) {
      addToast('Delete Failed', extractErrorMessage(err), 'error');
    }
  };

  return (
    <div>
      <div className="page-header">
        <div>
          <h2>Rules Management</h2>
          <p>Configure automated incident generation rules for temperature spikes, offline devices, and errors.</p>
        </div>
        <button className="btn btn-primary" onClick={openCreate}>
          <Plus size={16} />
          Create Rule
        </button>
      </div>

      <div className="card">
        <div className="card-header">
          <div>
            <h3 className="card-title">Configured Alert Rules</h3>
            <div className="card-subtitle">
              {rules.filter((r) => r.enabled).length} of {rules.length} rules currently enabled
            </div>
          </div>
        </div>
        <div className="table-wrap">
          {loading ? (
            <div className="card-body">Loading rules...</div>
          ) : rules.length === 0 ? (
            <div className="empty-state">
              <SlidersHorizontal size={28} color="#2563eb" />
              <h4>No rules configured</h4>
              <p>Create your first rule to automatically generate incidents from device telemetry.</p>
            </div>
          ) : (
            <table>
              <thead>
                <tr>
                  <th>Enabled</th>
                  <th>Rule Name</th>
                  <th>Rule Type</th>
                  <th>Condition</th>
                  <th>Severity</th>
                  <th>Actions</th>
                </tr>
              </thead>
              <tbody>
                {rules.map((rule) => (
                  <tr key={rule.id} style={{ opacity: rule.enabled ? 1 : 0.62 }}>
                    <td>
                      <label className="switch" title={rule.enabled ? 'Disable rule' : 'Enable rule'}>
                        <input type="checkbox" checked={rule.enabled} onChange={() => handleToggle(rule)} />
                        <span className="slider" />
                      </label>
                    </td>
                    <td>
                      <div style={{ fontWeight: 700 }}>{rule.name}</div>
                      {rule.description && (
                        <div style={{ fontSize: '0.76rem', color: '#64748b', marginTop: 2 }}>{rule.description}</div>
                      )}
                    </td>
                    <td className="mono" style={{ fontSize: '0.78rem' }}>{rule.ruleType}</td>
                    <td>
                      <span className="badge badge-blue">{describeCondition(rule)}</span>
                    </td>
                    <td><SeverityBadge severity={rule.severity} /></td>
                    <td>
                      <div className="btn-group">
                        <button className="btn btn-secondary btn-sm" onClick={() => openEdit(rule)}>
                          <Pencil size={14} /> Edit
                        </button>
                        <button className="btn btn-danger btn-sm" onClick={() => handleDelete(rule)}>
                          <Trash2 size={14} />
                        </button>
                      </div>
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          )}
        </div>
      </div>

      <div className="info-banner" style={{ marginTop: 18 }}>
        <div>
          <strong>External Notification Service:</strong>{' '}
          {simulateOutage ? 'SIMULATED OUTAGE (deliveries will fail & queue for retry)' : 'ONLINE (delivering incident alerts)'}
        </div>
        <div className="btn-group">
          <button className="btn btn-secondary btn-sm" onClick={handleRetryFailed}>
            <RefreshCw size={14} /> Retry Failed Alerts
          </button>
          <button
            className={`btn btn-sm ${simulateOutage ? 'btn-success' : 'btn-warning'}`}
            onClick={handleToggleOutage}
          >
            {simulateOutage ? <BellRing size={14} /> : <BellOff size={14} />}
            {simulateOutage ? 'Restore Notification Service' : 'Simulate Notification Outage'}
          </button>
        </div>
      </div>

      <div className="card" style={{ marginTop: 16 }}>
        <div className="card-header">
          <div>
            <h3 className="card-title">Rule Evaluation Audit Log</h3>
            <div className="card-subtitle">Explains why recent events did or did not create an incident</div>
          </div>
          <button className="btn btn-secondary btn-sm" onClick={loadRules}>
            <RefreshCw size={14} /> Refresh
          </button>
        </div>
        <div className="table-wrap">
          {evaluations.length === 0 ? (
            <div className="empty-state">No rule evaluations recorded yet.</div>
          ) : (
            <table>
              <thead>
                <tr>
                  <th>Device</th>
                  <th>Rule</th>
                  <th>Outcome</th>
                  <th>Reason</th>
                </tr>
              </thead>
              <tbody>
                {evaluations.map((ev) => (
                  <tr key={ev.id}>
                    <td className="mono">{ev.deviceId}</td>
                    <td>{ev.ruleName}</td>
                    <td>
                      <span
                        className={`badge ${
                          ev.outcome === 'INCIDENT_CREATED'
                            ? 'badge-red'
                            : ev.outcome === 'INCIDENT_DEDUPLICATED'
                              ? 'badge-amber'
                              : 'badge-slate'
                        }`}
                      >
                        {ev.outcome}
                      </span>
                    </td>
                    <td style={{ fontSize: '0.82rem', color: '#334155' }}>{ev.reason}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          )}
        </div>
      </div>

      {modalOpen && (
        <Modal
          title={editing ? `Edit Rule — ${editing.name}` : 'Create Alert Rule'}
          onClose={() => setModalOpen(false)}
          footer={
            <>
              <button className="btn btn-secondary" onClick={() => setModalOpen(false)}>Cancel</button>
              <button className="btn btn-primary" type="submit" form="rule-form" disabled={saving}>
                {saving ? 'Saving...' : editing ? 'Save Changes' : 'Create Rule'}
              </button>
            </>
          }
        >
          {formError && <div className="form-error">{formError}</div>}
          <form id="rule-form" onSubmit={handleSave}>
            <div className="form-group">
              <label className="form-label">Rule Name</label>
              <input
                className="input"
                value={form.name}
                onChange={(e) => setForm({ ...form, name: e.target.value })}
                placeholder="High Temperature Alert"
                required
              />
            </div>

            <div className="form-group">
              <label className="form-label">Description</label>
              <textarea
                className="textarea"
                style={{ minHeight: 62 }}
                value={form.description}
                onChange={(e) => setForm({ ...form, description: e.target.value })}
                placeholder="Triggers when sustained temperature exceeds operating safety limit."
              />
            </div>

            <div className="form-row">
              <div className="form-group">
                <label className="form-label">Rule Type</label>
                <select
                  className="select"
                  value={form.ruleType}
                  onChange={(e) => setForm({ ...form, ruleType: e.target.value })}
                >
                  <option value="TEMPERATURE_THRESHOLD">Temperature Threshold</option>
                  <option value="OFFLINE_DURATION">Offline Duration</option>
                  <option value="ERROR_EVENT">Error Event</option>
                  <option value="EVENT_TYPE">Generic Event Type</option>
                </select>
              </div>
              <div className="form-group">
                <label className="form-label">Incident Severity</label>
                <select
                  className="select"
                  value={form.severity}
                  onChange={(e) => setForm({ ...form, severity: e.target.value })}
                >
                  <option value="LOW">LOW</option>
                  <option value="MEDIUM">MEDIUM</option>
                  <option value="HIGH">HIGH</option>
                  <option value="CRITICAL">CRITICAL</option>
                </select>
              </div>
            </div>

            {form.ruleType !== 'ERROR_EVENT' && form.ruleType !== 'EVENT_TYPE' ? (
              <div className="form-row">
                <div className="form-group">
                  <label className="form-label">Comparison</label>
                  <select
                    className="select"
                    value={form.operator}
                    onChange={(e) => setForm({ ...form, operator: e.target.value })}
                  >
                    <option value="GT">Greater than (&gt;)</option>
                    <option value="GTE">Greater or equal (≥)</option>
                    <option value="LT">Less than (&lt;)</option>
                    <option value="LTE">Less or equal (≤)</option>
                    <option value="EQ">Equal (=)</option>
                  </select>
                </div>
                <div className="form-group">
                  <label className="form-label">
                    {form.ruleType === 'OFFLINE_DURATION' ? 'Threshold (minutes)' : 'Threshold (°C)'}
                  </label>
                  <input
                    type="number"
                    step="0.1"
                    className="input"
                    value={form.thresholdValue}
                    onChange={(e) => setForm({ ...form, thresholdValue: e.target.value })}
                    required
                  />
                </div>
              </div>
            ) : (
              <div className="form-group">
                <label className="form-label">
                  {form.ruleType === 'EVENT_TYPE'
                    ? 'Target Event Type (e.g. HEARTBEAT or STATUS:OFFLINE)'
                    : 'Optional Error Keyword Filter'}
                </label>
                <input
                  className="input"
                  value={form.conditionValue}
                  onChange={(e) => setForm({ ...form, conditionValue: e.target.value })}
                  placeholder={
                    form.ruleType === 'EVENT_TYPE'
                      ? 'HEARTBEAT or STATUS:OFFLINE'
                      : 'Leave blank to match every ERROR event'
                  }
                />
              </div>
            )}

            <label style={{ display: 'flex', alignItems: 'center', gap: 10, fontSize: '0.86rem', cursor: 'pointer' }}>
              <input
                type="checkbox"
                checked={form.enabled}
                onChange={(e) => setForm({ ...form, enabled: e.target.checked })}
              />
              Enable this rule immediately after saving
            </label>
          </form>
        </Modal>
      )}
    </div>
  );
}
