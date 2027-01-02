import React, { useEffect, useState, useCallback, useMemo } from 'react';
import { Eye, Pencil, Plus, Search, Trash2 } from 'lucide-react';
import { devicesApi } from '../api/client';
import { useLiveData } from '../context/LiveDataContext';
import { DeviceStatusBadge, EventTypeBadge } from '../components/StatusBadge';
import Modal from '../components/Modal';
import { extractErrorMessage, formatRelativeTime, formatTemp, formatTimestamp } from '../utils/format';

const EMPTY_FORM = {
  deviceId: '',
  deviceName: '',
  location: '',
  deviceType: 'Industrial Sensor',
  firmwareVersion: 'v1.0.0',
  status: 'OFFLINE',
};

export default function DevicesPage() {
  const { subscribe, addToast } = useLiveData();
  const [devices, setDevices] = useState([]);
  const [loading, setLoading] = useState(true);
  const [search, setSearch] = useState('');
  const [statusFilter, setStatusFilter] = useState('ALL');

  const [formOpen, setFormOpen] = useState(false);
  const [editingDevice, setEditingDevice] = useState(null);
  const [formData, setFormData] = useState(EMPTY_FORM);
  const [formError, setFormError] = useState('');
  const [saving, setSaving] = useState(false);

  const [detailDevice, setDetailDevice] = useState(null);
  const [detailEvents, setDetailEvents] = useState([]);
  const [detailLoading, setDetailLoading] = useState(false);

  const loadDevices = useCallback(async () => {
    try {
      const res = await devicesApi.list();
      setDevices(res.data || []);
    } catch (err) {
      addToast('Load Failed', extractErrorMessage(err), 'error');
    } finally {
      setLoading(false);
    }
  }, [addToast]);

  useEffect(() => {
    loadDevices();
  }, [loadDevices]);

  useEffect(() => {
    return subscribe((msg) => {
      if (msg.type === 'WS_RECONNECTED') {
        loadDevices();
      } else if (msg.type === 'DEVICE_UPDATED' && msg.data) {
        setDevices((prev) => {
          const idx = prev.findIndex((d) => d.deviceId === msg.data.deviceId);
          if (idx === -1) return [...prev, msg.data].sort((a, b) => a.deviceId.localeCompare(b.deviceId));
          const copy = [...prev];
          copy[idx] = msg.data;
          return copy;
        });
      } else if (msg.type === 'DEVICE_DELETED') {
        setDevices((prev) => prev.filter((d) => d.deviceId !== msg.data));
      }
    });
  }, [subscribe, loadDevices]);

  const filtered = useMemo(() => {
    const q = search.trim().toLowerCase();
    return devices.filter((d) => {
      if (statusFilter !== 'ALL' && d.status !== statusFilter) return false;
      if (!q) return true;
      return (
        d.deviceId.toLowerCase().includes(q) ||
        d.deviceName.toLowerCase().includes(q) ||
        d.location.toLowerCase().includes(q)
      );
    });
  }, [devices, search, statusFilter]);

  const openAdd = () => {
    setEditingDevice(null);
    setFormData(EMPTY_FORM);
    setFormError('');
    setFormOpen(true);
  };

  const openEdit = (device) => {
    setEditingDevice(device);
    setFormData({
      deviceId: device.deviceId,
      deviceName: device.deviceName,
      location: device.location,
      deviceType: device.deviceType || 'Industrial Sensor',
      firmwareVersion: device.firmwareVersion || 'v1.0.0',
      status: device.status,
    });
    setFormError('');
    setFormOpen(true);
  };

  const openDetails = async (device) => {
    setDetailDevice(device);
    setDetailLoading(true);
    setDetailEvents([]);
    try {
      const res = await devicesApi.getEvents(device.deviceId, 15);
      setDetailEvents(res.data || []);
    } catch {
      setDetailEvents([]);
    } finally {
      setDetailLoading(false);
    }
  };

  const handleSave = async (e) => {
    e.preventDefault();
    setFormError('');
    setSaving(true);
    try {
      if (editingDevice) {
        await devicesApi.update(editingDevice.deviceId, {
          deviceName: formData.deviceName,
          location: formData.location,
          deviceType: formData.deviceType,
          firmwareVersion: formData.firmwareVersion,
          status: formData.status,
        });
        addToast('Device Updated', `${editingDevice.deviceId} saved successfully`, 'success');
      } else {
        await devicesApi.create({
          deviceId: formData.deviceId,
          deviceName: formData.deviceName,
          location: formData.location,
          deviceType: formData.deviceType,
          firmwareVersion: formData.firmwareVersion,
        });
        addToast('Device Registered', `${formData.deviceId.toUpperCase()} added to fleet`, 'success');
      }
      setFormOpen(false);
      loadDevices();
    } catch (err) {
      setFormError(extractErrorMessage(err));
    } finally {
      setSaving(false);
    }
  };

  const handleDelete = async (device) => {
    if (!window.confirm(`Delete device ${device.deviceId} and all associated events/incidents?`)) return;
    try {
      await devicesApi.remove(device.deviceId);
      addToast('Device Deleted', `${device.deviceId} removed`, 'info');
      loadDevices();
    } catch (err) {
      addToast('Delete Failed', extractErrorMessage(err), 'error');
    }
  };

  return (
    <div>
      <div className="page-header">
        <div>
          <h2>Registered Devices</h2>
          <p>Register, edit, and monitor real-time online/offline status across all machines.</p>
        </div>
        <button className="btn btn-primary" onClick={openAdd}>
          <Plus size={16} />
          Add Device
        </button>
      </div>

      <div className="card">
        <div className="toolbar">
          <div className="search-box">
            <Search size={16} />
            <input
              className="input"
              placeholder="Search by ID, name, or location..."
              value={search}
              onChange={(e) => setSearch(e.target.value)}
            />
          </div>
          <select className="select" value={statusFilter} onChange={(e) => setStatusFilter(e.target.value)}>
            <option value="ALL">All Statuses</option>
            <option value="ONLINE">Online</option>
            <option value="WARNING">Warning</option>
            <option value="ERROR">Error</option>
            <option value="OFFLINE">Offline</option>
          </select>
          <span style={{ marginLeft: 'auto', fontSize: '0.82rem', color: '#64748b' }}>
            Showing {filtered.length} of {devices.length} devices
          </span>
        </div>

        <div className="table-wrap">
          {loading ? (
            <div className="card-body">Loading devices...</div>
          ) : filtered.length === 0 ? (
            <div className="empty-state">
              <h4>No matching devices</h4>
              <p>Try adjusting your search or register a new industrial device.</p>
            </div>
          ) : (
            <table>
              <thead>
                <tr>
                  <th>Device ID</th>
                  <th>Device Name</th>
                  <th>Location</th>
                  <th>Status</th>
                  <th>Last Seen</th>
                  <th>Current Temp</th>
                  <th>Actions</th>
                </tr>
              </thead>
              <tbody>
                {filtered.map((dev) => (
                  <tr key={dev.deviceId}>
                    <td className="mono" style={{ fontWeight: 700, color: '#1d4ed8' }}>{dev.deviceId}</td>
                    <td>
                      <div style={{ fontWeight: 600 }}>{dev.deviceName}</div>
                      <div style={{ fontSize: '0.75rem', color: '#64748b' }}>
                        {dev.deviceType} • {dev.firmwareVersion || 'v1.0.0'}
                      </div>
                    </td>
                    <td>{dev.location}</td>
                    <td><DeviceStatusBadge status={dev.status} /></td>
                    <td>
                      <div style={{ fontSize: '0.83rem' }}>{formatRelativeTime(dev.lastSeen)}</div>
                      <div style={{ fontSize: '0.72rem', color: '#64748b' }}>{formatTimestamp(dev.lastSeen)}</div>
                    </td>
                    <td>
                      <span style={{ fontWeight: 700, color: dev.currentTemperature > 80 ? '#dc2626' : '#0f172a' }}>
                        {formatTemp(dev.currentTemperature)}
                      </span>
                    </td>
                    <td>
                      <div className="btn-group">
                        <button className="btn btn-secondary btn-sm" onClick={() => openDetails(dev)} title="View details">
                          <Eye size={14} /> View
                        </button>
                        <button className="btn btn-secondary btn-sm" onClick={() => openEdit(dev)} title="Edit device">
                          <Pencil size={14} />
                        </button>
                        <button className="btn btn-danger btn-sm" onClick={() => handleDelete(dev)} title="Delete device">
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

      {formOpen && (
        <Modal
          title={editingDevice ? `Edit Device — ${editingDevice.deviceId}` : 'Register New Device'}
          onClose={() => setFormOpen(false)}
          footer={
            <>
              <button className="btn btn-secondary" onClick={() => setFormOpen(false)}>Cancel</button>
              <button className="btn btn-primary" type="submit" form="device-form" disabled={saving}>
                {saving ? 'Saving...' : editingDevice ? 'Save Changes' : 'Register Device'}
              </button>
            </>
          }
        >
          {formError && <div className="form-error">{formError}</div>}
          <form id="device-form" onSubmit={handleSave}>
            <div className="form-row">
              <div className="form-group">
                <label className="form-label">Device ID</label>
                <input
                  className="input mono"
                  value={formData.deviceId}
                  onChange={(e) => setFormData({ ...formData, deviceId: e.target.value })}
                  placeholder="DEV-201"
                  disabled={!!editingDevice}
                  required
                />
              </div>
              <div className="form-group">
                <label className="form-label">Firmware Version</label>
                <input
                  className="input"
                  value={formData.firmwareVersion}
                  onChange={(e) => setFormData({ ...formData, firmwareVersion: e.target.value })}
                  placeholder="v2.4.0"
                />
              </div>
            </div>

            <div className="form-group">
              <label className="form-label">Device Name</label>
              <input
                className="input"
                value={formData.deviceName}
                onChange={(e) => setFormData({ ...formData, deviceName: e.target.value })}
                placeholder="Turbine Generator D4"
                required
              />
            </div>

            <div className="form-row">
              <div className="form-group">
                <label className="form-label">Location</label>
                <input
                  className="input"
                  value={formData.location}
                  onChange={(e) => setFormData({ ...formData, location: e.target.value })}
                  placeholder="Plant C - Sector 2"
                  required
                />
              </div>
              <div className="form-group">
                <label className="form-label">Device Type</label>
                <input
                  className="input"
                  value={formData.deviceType}
                  onChange={(e) => setFormData({ ...formData, deviceType: e.target.value })}
                  placeholder="Industrial Sensor"
                />
              </div>
            </div>

            {editingDevice && (
              <div className="form-group">
                <label className="form-label">Operational Status</label>
                <select
                  className="select"
                  value={formData.status}
                  onChange={(e) => setFormData({ ...formData, status: e.target.value })}
                >
                  <option value="ONLINE">ONLINE</option>
                  <option value="WARNING">WARNING</option>
                  <option value="ERROR">ERROR</option>
                  <option value="OFFLINE">OFFLINE</option>
                </select>
              </div>
            )}
          </form>
        </Modal>
      )}

      {detailDevice && (
        <Modal
          title={`Device Details — ${detailDevice.deviceId}`}
          wide
          onClose={() => setDetailDevice(null)}
          footer={<button className="btn btn-secondary" onClick={() => setDetailDevice(null)}>Close</button>}
        >
          <div className="detail-grid">
            <div className="detail-item">
              <div className="detail-label">Device Name</div>
              <div className="detail-value">{detailDevice.deviceName}</div>
            </div>
            <div className="detail-item">
              <div className="detail-label">Status</div>
              <div className="detail-value"><DeviceStatusBadge status={detailDevice.status} /></div>
            </div>
            <div className="detail-item">
              <div className="detail-label">Location</div>
              <div className="detail-value">{detailDevice.location}</div>
            </div>
            <div className="detail-item">
              <div className="detail-label">Current Temperature</div>
              <div className="detail-value">{formatTemp(detailDevice.currentTemperature)}</div>
            </div>
            <div className="detail-item">
              <div className="detail-label">Last Seen</div>
              <div className="detail-value">{formatTimestamp(detailDevice.lastSeen)}</div>
            </div>
            <div className="detail-item">
              <div className="detail-label">Firmware / Type</div>
              <div className="detail-value">{detailDevice.firmwareVersion} • {detailDevice.deviceType}</div>
            </div>
          </div>

          <h4 style={{ margin: '14px 0 8px', fontSize: '0.88rem' }}>Recent Telemetry Events</h4>
          <div className="card" style={{ boxShadow: 'none' }}>
            <div className="table-wrap">
              {detailLoading ? (
                <div className="card-body">Loading device events...</div>
              ) : detailEvents.length === 0 ? (
                <div className="card-body" style={{ color: '#64748b', fontSize: '0.84rem' }}>
                  No events recorded for this device yet.
                </div>
              ) : (
                <table>
                  <thead>
                    <tr>
                      <th>Event ID</th>
                      <th>Type</th>
                      <th>Timestamp</th>
                      <th>Payload</th>
                    </tr>
                  </thead>
                  <tbody>
                    {detailEvents.map((e) => (
                      <tr key={e.id}>
                        <td className="mono">{e.eventId}</td>
                        <td><EventTypeBadge type={e.eventType} /></td>
                        <td style={{ fontSize: '0.78rem', whiteSpace: 'nowrap' }}>{formatTimestamp(e.eventTimestamp)}</td>
                        <td className="mono payload-cell" style={{ maxWidth: 240 }}>{e.payload}</td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              )}
            </div>
          </div>
        </Modal>
      )}
    </div>
  );
}
