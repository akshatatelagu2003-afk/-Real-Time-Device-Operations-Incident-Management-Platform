import React, { useState } from 'react';
import { Navigate, useNavigate } from 'react-router-dom';
import { Activity, ArrowRight, Lock, User } from 'lucide-react';
import { useAuth } from '../context/AuthContext';
import { extractErrorMessage } from '../utils/format';

export default function LoginPage() {
  const { isAuthenticated, login, register } = useAuth();
  const navigate = useNavigate();

  const [mode, setMode] = useState('login');
  const [username, setUsername] = useState('');
  const [password, setPassword] = useState('');
  const [email, setEmail] = useState('');
  const [fullName, setFullName] = useState('');
  const [error, setError] = useState('');
  const [submitting, setSubmitting] = useState(false);

  if (isAuthenticated) {
    return <Navigate to="/dashboard" replace />;
  }

  const handleSubmit = async (e) => {
    e.preventDefault();
    setError('');
    setSubmitting(true);
    try {
      if (mode === 'login') {
        await login(username, password);
      } else {
        await register({ username, password, email, fullName });
      }
      navigate('/dashboard');
    } catch (err) {
      setError(extractErrorMessage(err, 'Authentication failed. Check your credentials and backend server.'));
    } finally {
      setSubmitting(false);
    }
  };

  const fillDemo = (u, p) => {
    setMode('login');
    setUsername(u);
    setPassword(p);
    setError('');
  };

  return (
    <div className="login-page">
      <div className="login-hero">
        <div className="login-hero-brand">
          <div className="brand-icon" style={{ background: 'rgba(255,255,255,0.18)', boxShadow: 'none' }}>
            <Activity size={20} />
          </div>
          <div>
            <div style={{ fontWeight: 700, fontSize: '1.05rem' }}>Device Operations Platform</div>
            <div style={{ fontSize: '0.76rem', color: 'rgba(255,255,255,0.72)' }}>
              Industrial IoT Monitoring &amp; Incident Response
            </div>
          </div>
        </div>

        <div>
          <h1>Real-time visibility across every connected machine.</h1>
          <p>
            Ingest high-throughput telemetry, detect anomalies automatically with configurable rules,
            prevent duplicate incidents, and coordinate operator responses over live WebSocket streams.
          </p>

          <div className="login-feature-list">
            <div className="login-feature">
              <strong>Real-Time WebSocket Feed</strong>
              <span>Instant event &amp; incident push without refreshing the console.</span>
            </div>
            <div className="login-feature">
              <strong>Resilient Event Ingestion</strong>
              <span>Duplicate suppression, delayed &amp; out-of-order replay protection.</span>
            </div>
            <div className="login-feature">
              <strong>Configurable Rule Engine</strong>
              <span>Temperature thresholds, offline timers, and ERROR alerts.</span>
            </div>
            <div className="login-feature">
              <strong>Built-In Java Simulator</strong>
              <span>Simulate disconnects, buffering, replay, and fault injection.</span>
            </div>
          </div>
        </div>

        <div style={{ fontSize: '0.78rem', color: 'rgba(255,255,255,0.62)' }}>
          Spring Boot • MySQL • WebSocket • React • Java Simulator
        </div>
      </div>

      <div className="login-form-side">
        <div className="login-card">
          <h2>{mode === 'login' ? 'Operator Sign In' : 'Create Operator Account'}</h2>
          <p className="subtitle">
            {mode === 'login'
              ? 'Sign in to access the Device Operations Platform dashboard.'
              : 'Register a new operator profile to monitor industrial devices.'}
          </p>

          {error && <div className="form-error">{error}</div>}

          <form onSubmit={handleSubmit}>
            {mode === 'register' && (
              <>
                <div className="form-group">
                  <label className="form-label" htmlFor="fullName">Full Name</label>
                  <input
                    id="fullName"
                    className="input"
                    value={fullName}
                    onChange={(e) => setFullName(e.target.value)}
                    placeholder="Priya Nair"
                    required
                  />
                </div>
                <div className="form-group">
                  <label className="form-label" htmlFor="email">Work Email</label>
                  <input
                    id="email"
                    type="email"
                    className="input"
                    value={email}
                    onChange={(e) => setEmail(e.target.value)}
                    placeholder="operator@company.com"
                    required
                  />
                </div>
              </>
            )}

            <div className="form-group">
              <label className="form-label" htmlFor="username">Username</label>
              <div style={{ position: 'relative' }}>
                <User size={16} color="#64748b" style={{ position: 'absolute', left: 10, top: 11 }} />
                <input
                  id="username"
                  className="input"
                  style={{ width: '100%', paddingLeft: 34 }}
                  value={username}
                  onChange={(e) => setUsername(e.target.value)}
                  placeholder="admin"
                  autoComplete="username"
                  required
                />
              </div>
            </div>

            <div className="form-group">
              <label className="form-label" htmlFor="password">Password</label>
              <div style={{ position: 'relative' }}>
                <Lock size={16} color="#64748b" style={{ position: 'absolute', left: 10, top: 11 }} />
                <input
                  id="password"
                  type="password"
                  className="input"
                  style={{ width: '100%', paddingLeft: 34 }}
                  value={password}
                  onChange={(e) => setPassword(e.target.value)}
                  placeholder="••••••••"
                  autoComplete="current-password"
                  required
                />
              </div>
            </div>

            <button
              type="submit"
              className="btn btn-primary"
              style={{ width: '100%', padding: '10px 14px', marginTop: 4 }}
              disabled={submitting}
            >
              {submitting ? 'Authenticating...' : mode === 'login' ? 'Sign In to Console' : 'Create Account'}
              <ArrowRight size={16} />
            </button>
          </form>

          <div style={{ marginTop: 14, textAlign: 'center', fontSize: '0.83rem', color: '#64748b' }}>
            {mode === 'login' ? (
              <>
                Need an operator account?{' '}
                <button
                  type="button"
                  className="btn-ghost"
                  style={{ border: 'none', cursor: 'pointer', color: '#2563eb', fontWeight: 600, padding: 0 }}
                  onClick={() => { setMode('register'); setError(''); }}
                >
                  Register
                </button>
              </>
            ) : (
              <>
                Already have an account?{' '}
                <button
                  type="button"
                  className="btn-ghost"
                  style={{ border: 'none', cursor: 'pointer', color: '#2563eb', fontWeight: 600, padding: 0 }}
                  onClick={() => { setMode('login'); setError(''); }}
                >
                  Sign in
                </button>
              </>
            )}
          </div>

          <div className="demo-creds">
            <strong>Demo Accounts (seeded automatically on startup):</strong>
            <div className="demo-creds-btns">
              <button type="button" className="btn btn-secondary btn-sm" onClick={() => fillDemo('admin', 'admin123')}>
                Fill Admin (admin / admin123)
              </button>
              <button type="button" className="btn btn-secondary btn-sm" onClick={() => fillDemo('operator', 'operator123')}>
                Fill Operator
              </button>
            </div>
          </div>
        </div>
      </div>
    </div>
  );
}
