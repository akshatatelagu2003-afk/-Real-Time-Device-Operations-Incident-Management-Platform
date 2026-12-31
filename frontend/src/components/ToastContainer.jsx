import React from 'react';
import { AlertTriangle, CheckCircle2, Info, X } from 'lucide-react';
import { useLiveData } from '../context/LiveDataContext';

export default function ToastContainer() {
  const { toasts, dismissToast } = useLiveData();
  if (!toasts.length) return null;

  return (
    <div className="toast-container" aria-live="polite">
      {toasts.map((t) => {
        const Icon =
          t.variant === 'error' || t.variant === 'warning'
            ? AlertTriangle
            : t.variant === 'success'
            ? CheckCircle2
            : Info;
        const iconColor =
          t.variant === 'error'
            ? '#dc2626'
            : t.variant === 'warning'
            ? '#d97706'
            : t.variant === 'success'
            ? '#059669'
            : '#2563eb';
        return (
          <div key={t.id} className={`toast ${t.variant}`}>
            <Icon size={18} color={iconColor} style={{ flexShrink: 0, marginTop: 1 }} />
            <div style={{ flex: 1 }}>
              <div className="toast-title">{t.title}</div>
              <div className="toast-message">{t.message}</div>
            </div>
            <button
              className="btn btn-ghost"
              style={{ padding: 2 }}
              onClick={() => dismissToast(t.id)}
              aria-label="Dismiss notification"
            >
              <X size={14} />
            </button>
          </div>
        );
      })}
    </div>
  );
}
