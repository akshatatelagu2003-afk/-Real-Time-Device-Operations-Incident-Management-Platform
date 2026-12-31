import React from 'react';

export function DeviceStatusBadge({ status }) {
  const map = {
    ONLINE: { cls: 'badge-green', label: 'ONLINE' },
    WARNING: { cls: 'badge-amber', label: 'WARNING' },
    ERROR: { cls: 'badge-red', label: 'ERROR' },
    OFFLINE: { cls: 'badge-slate', label: 'OFFLINE' },
  };
  const cfg = map[status] || { cls: 'badge-slate', label: status || 'UNKNOWN' };
  return (
    <span className={`badge ${cfg.cls}`}>
      <span className="badge-dot" />
      {cfg.label}
    </span>
  );
}

export function IncidentStatusBadge({ status }) {
  const map = {
    OPEN: 'badge-red',
    ACKNOWLEDGED: 'badge-amber',
    RESOLVED: 'badge-green',
  };
  return <span className={`badge ${map[status] || 'badge-slate'}`}>{status}</span>;
}

export function SeverityBadge({ severity }) {
  const map = {
    CRITICAL: 'badge-red',
    HIGH: 'badge-amber',
    MEDIUM: 'badge-blue',
    LOW: 'badge-slate',
  };
  return <span className={`badge ${map[severity] || 'badge-slate'}`}>{severity}</span>;
}

export function EventTypeBadge({ type }) {
  const map = {
    TEMPERATURE: 'badge-blue',
    STATUS: 'badge-green',
    HEARTBEAT: 'badge-slate',
    ERROR: 'badge-red',
  };
  return <span className={`badge ${map[type] || 'badge-slate'}`}>{type}</span>;
}
