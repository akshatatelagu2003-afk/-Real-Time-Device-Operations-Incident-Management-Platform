import React, { useEffect, useState, useCallback } from 'react';
import {
  AlertOctagon,
  Copy,
  Flame,
  Play,
  Plus,
  RefreshCw,
  Square,
  Trash2,
  Wifi,
  WifiOff,
  Zap,
} from 'lucide-react';
import { devicesApi, simulatorApi, SIMULATOR_URL } from '../api/client';
import { useLiveData } from '../context/LiveDataContext';
import { extractErrorMessage, formatTemp } from '../utils/format';

export default function SimulatorPage() {
  const { addToast } = useLiveData();
  const [simStatus, setSimStatus] = useState(null);
  const [offlineError, setOfflineError] = useState('');
  const [busyId, setBusyId] = useState(null);
  const [showAddForm, setShowAddForm] = useState(false);
  const [newDevice, setNewDevice] = useState({
    deviceId: '',
    deviceName: '',
    location: '',
    baselineTemp: '50',
  });

  const loadStatus = useCallback(async () => {
    try {
      const res = await simulatorApi.status();
      setSimStatus(res.data);
      setOfflineError('');
    } catch {
      setSimStatus(null);
      setOfflineError(`Cannot reach the Java Device Simulator at ${SIMULATOR_URL}.`);
    }
  }, []);

  useEffect(() => {
    loadStatus();
    const timer = setInterval(loadStatus, 2500);
    return () => clearInterval(timer);
  }, [loadStatus]);

  const runGlobal = async (fn, label) => {
    setBusyId('global');
    try {
      const res = await fn();
      setSimStatus(res.data);
      addToast('Simulator Updated', label, 'success');
    } catch (err) {
      addToast('Simulator Error', extractErrorMessage(err), 'error');
    } finally {
      setBusyId(null);
    }
  };

  const runDevice = async (deviceId, action, label) => {
    setBusyId(`${deviceId}:${action}`);
    try {
      const res = await simulatorApi.deviceAction(deviceId, action);
      if (action === 'reconnect') {
        addToast(
          'Device Reconnected',
          `${deviceId} replayed ${res.data?.replayed ?? 0} buffered event(s)`,
          'success'
        );
      } else {
        addToast('Action Sent', `${deviceId}: ${label}`, action === 'error' || action === 'spike' ? 'warning' : 'info');
      }
      loadStatus();
    } catch (err) {
      addToast('Action Failed', extractErrorMessage(err), 'error');
    } finally {
      setBusyId(null);
    }
  };

  const handleAddDevice = async (e) => {
    e.preventDefault();
    const id = newDevice.deviceId.trim().toUpperCase();
    if (!id) return;
    setBusyId('add');
    try {
      try {
        await devicesApi.create({
          deviceId: id,
          deviceName: newDevice.deviceName.trim() || id,
          location: newDevice.location.trim() || 'Factory Floor',
          deviceType: 'Industrial Sensor',
          firmwareVersion: 'v1.0.0',
        });
      } catch (err) {
        if (err.response?.status !== 409) {
          throw err;
        }
      }
      await simulatorApi.addDevice({
        deviceId: id,
        deviceName: newDevice.deviceName.trim() || id,
        location: newDevice.location.trim() || 'Factory Floor',
        baselineTemp: Number(newDevice.baselineTemp) || 50,
      });
      addToast('Device Added', `${id} added to simulator`, 'success');
      setNewDevice({ deviceId: '', deviceName: '', location: '', baselineTemp: '50' });
      setShowAddForm(false);
      loadStatus();
    } catch (err) {
      addToast('Add Failed', extractErrorMessage(err), 'error');
    } finally {
      setBusyId(null);
    }
  };

  const handleRemoveDevice = async (deviceId) => {
    setBusyId(`${deviceId}:remove`);
    try {
      const res = await simulatorApi.removeDevice(deviceId);
      setSimStatus(res.data);
      addToast('Device Removed', `${deviceId} removed from simulator`, 'info');
    } catch (err) {
      addToast('Remove Failed', extractErrorMessage(err), 'error');
    } finally {
      setBusyId(null);
    }
  };

  return (
    <div>
      <div className="page-header">
        <div>
          <h2>Java Device Simulator Control Panel</h2>
          <p>
            Start, stop, disconnect, replay buffered events, and inject faults across{' '}
            {simStatus?.devices?.length ?? 0} simulated IoT device(s).
          </p>
        </div>
        <div className="btn-group">
          <button className="btn btn-secondary" onClick={loadStatus}>
            <RefreshCw size={15} />
            Refresh
          </button>
          {simStatus && (
            <>
              <button
                className="btn btn-secondary"
                disabled={busyId === 'global'}
                onClick={() => runGlobal(simulatorApi.sync, 'Synced devices from backend')}
              >
                <RefreshCw size={15} /> Sync Backend
              </button>
              <button
                className="btn btn-primary"
                onClick={() => setShowAddForm((v) => !v)}
              >
                <Plus size={15} /> Add Device
              </button>
              <button
                className="btn btn-success"
                disabled={busyId === 'global'}
                onClick={() => runGlobal(simulatorApi.startAll, 'All simulated devices started')}
              >
                <Play size={15} /> Start All
              </button>
              <button
                className="btn btn-danger"
                disabled={busyId === 'global'}
                onClick={() => runGlobal(simulatorApi.stopAll, 'All simulated devices stopped')}
              >
                <Square size={15} /> Stop All
              </button>
            </>
          )}
        </div>
      </div>

      {showAddForm && simStatus && (
        <div className="card" style={{ marginBottom: 16 }}>
          <div className="card-body">
            <form
              onSubmit={handleAddDevice}
              style={{ display: 'flex', flexWrap: 'wrap', gap: 10, alignItems: 'flex-end' }}
            >
              <div>
                <label className="form-label" htmlFor="sim-dev-id">Device ID</label>
                <input
                  id="sim-dev-id"
                  className="input"
                  placeholder="DEV-107"
                  value={newDevice.deviceId}
                  onChange={(e) => setNewDevice((p) => ({ ...p, deviceId: e.target.value }))}
                  required
                />
              </div>
              <div>
                <label className="form-label" htmlFor="sim-dev-name">Device Name</label>
                <input
                  id="sim-dev-name"
                  className="input"
                  placeholder="Turbine Monitor T7"
                  value={newDevice.deviceName}
                  onChange={(e) => setNewDevice((p) => ({ ...p, deviceName: e.target.value }))}
                />
              </div>
              <div>
                <label className="form-label" htmlFor="sim-dev-loc">Location</label>
                <input
                  id="sim-dev-loc"
                  className="input"
                  placeholder="Plant C - Bay 2"
                  value={newDevice.location}
                  onChange={(e) => setNewDevice((p) => ({ ...p, location: e.target.value }))}
                />
              </div>
              <div style={{ width: 110 }}>
                <label className="form-label" htmlFor="sim-dev-temp">Base Temp (°C)</label>
                <input
                  id="sim-dev-temp"
                  type="number"
                  className="input"
                  value={newDevice.baselineTemp}
                  onChange={(e) => setNewDevice((p) => ({ ...p, baselineTemp: e.target.value }))}
                />
              </div>
              <button className="btn btn-primary" type="submit" disabled={busyId === 'add'}>
                {busyId === 'add' ? 'Adding...' : 'Add & Start'}
              </button>
            </form>
          </div>
        </div>
      )}

      {offlineError ? (
        <div className="card">
          <div className="card-body">
            <h3 style={{ marginTop: 0 }}>Simulator is not running</h3>
            <p style={{ color: '#475569', fontSize: '0.9rem' }}>
              {offlineError} Start the standalone Java simulator process in a terminal and this panel will connect automatically:
            </p>
            <div className="code-box">
              cd simulator{'\n'}
              mvn package{'\n'}
              java -jar target/device-simulator-1.0.0.jar
            </div>
          </div>
        </div>
      ) : !simStatus ? (
        <div className="card"><div className="card-body">Connecting to Java Device Simulator...</div></div>
      ) : (
        <>
          <div className="info-banner">
            <div>
              Target backend: <strong className="mono">{simStatus.backendUrl}</strong>
              {' '}• Emit interval: <strong>{simStatus.intervalSeconds}s</strong>
              {' '}• Random anomalies: <strong>{simStatus.autoAnomalies ? 'ON' : 'OFF'}</strong>
            </div>
            <button
              className="btn btn-secondary btn-sm"
              disabled={busyId === 'global'}
              onClick={() =>
                runGlobal(
                  simulatorApi.toggleAnomalies,
                  `Random anomalies turned ${simStatus.autoAnomalies ? 'OFF' : 'ON'}`
                )
              }
            >
              <Zap size={14} />
              {simStatus.autoAnomalies ? 'Disable Random Anomalies' : 'Enable Random Anomalies'}
            </button>
          </div>

          <div className="grid-sim">
            {simStatus.devices.map((d) => (
              <div className="sim-card" key={d.deviceId}>
                <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'flex-start', gap: 10 }}>
                  <div>
                    <div className="mono" style={{ fontWeight: 700, color: '#1d4ed8', fontSize: '0.92rem' }}>
                      {d.deviceId}
                    </div>
                    <div style={{ fontWeight: 700 }}>{d.deviceName}</div>
                    <div style={{ fontSize: '0.75rem', color: '#64748b' }}>{d.location}</div>
                  </div>
                  <div style={{ display: 'flex', flexDirection: 'column', alignItems: 'flex-end', gap: 4 }}>
                    <span className={`badge ${d.running ? 'badge-green' : 'badge-slate'}`}>
                      {d.running ? 'RUNNING' : 'STOPPED'}
                    </span>
                    <span className={`badge ${d.connected ? 'badge-blue' : 'badge-amber'}`}>
                      {d.connected ? 'CONNECTED' : 'DISCONNECTED'}
                    </span>
                  </div>
                </div>

                <div className="sim-metrics">
                  <div className="sim-metric-box">
                    <div className="num">{d.sentCount}</div>
                    <div className="lbl">Sent</div>
                  </div>
                  <div className="sim-metric-box">
                    <div className="num" style={{ color: d.bufferSize > 0 ? '#b45309' : undefined }}>
                      {d.bufferSize}
                    </div>
                    <div className="lbl">Buffered</div>
                  </div>
                  <div className="sim-metric-box">
                    <div className="num" style={{ color: d.lastTemperature > 80 ? '#dc2626' : undefined }}>
                      {formatTemp(d.lastTemperature)}
                    </div>
                    <div className="lbl">Last Temp</div>
                  </div>
                </div>

                <div style={{ fontSize: '0.76rem', color: '#475569', background: '#f8fafc', padding: '7px 10px', borderRadius: 7, border: '1px solid #e2e8f0' }}>
                  <strong>Last:</strong> {d.lastResult}
                  {d.replayedCount > 0 && (
                    <span style={{ color: '#2563eb', fontWeight: 600 }}> • {d.replayedCount} replayed</span>
                  )}
                </div>

                <div className="btn-group">
                  {d.running ? (
                    <button
                      className="btn btn-secondary btn-sm"
                      onClick={() => runDevice(d.deviceId, 'stop', 'Stopped')}
                    >
                      <Square size={13} /> Stop
                    </button>
                  ) : (
                    <button
                      className="btn btn-success btn-sm"
                      onClick={() => runDevice(d.deviceId, 'start', 'Started')}
                    >
                      <Play size={13} /> Start
                    </button>
                  )}

                  {d.connected ? (
                    <button
                      className="btn btn-warning btn-sm"
                      onClick={() => runDevice(d.deviceId, 'disconnect', 'Disconnected & buffering')}
                    >
                      <WifiOff size={13} /> Disconnect
                    </button>
                  ) : (
                    <button
                      className="btn btn-primary btn-sm"
                      onClick={() => runDevice(d.deviceId, 'reconnect', 'Reconnected & replayed')}
                    >
                      <Wifi size={13} /> Reconnect ({d.bufferSize})
                    </button>
                  )}

                  <button
                    className="btn btn-danger btn-sm"
                    onClick={() => runDevice(d.deviceId, 'spike', 'Temperature spike emitted')}
                  >
                    <Flame size={13} /> Temp Spike
                  </button>
                  <button
                    className="btn btn-danger btn-sm"
                    onClick={() => runDevice(d.deviceId, 'error', 'ERROR event emitted')}
                  >
                    <AlertOctagon size={13} /> Error
                  </button>
                  <button
                    className="btn btn-secondary btn-sm"
                    onClick={() => runDevice(d.deviceId, 'duplicate', 'Duplicate event resent')}
                    title="Resends the previous eventId to verify duplicate prevention"
                  >
                    <Copy size={13} /> Dup Test
                  </button>
                  <button
                    className="btn btn-secondary btn-sm"
                    disabled={busyId === `${d.deviceId}:remove`}
                    onClick={() => handleRemoveDevice(d.deviceId)}
                    title="Remove device from simulator (re-sync to restore)"
                  >
                    <Trash2 size={13} /> Remove
                  </button>
                </div>
              </div>
            ))}
          </div>
        </>
      )}
    </div>
  );
}
