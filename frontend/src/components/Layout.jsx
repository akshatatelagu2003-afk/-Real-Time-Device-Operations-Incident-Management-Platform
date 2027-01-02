import React, { useState } from 'react';
import { NavLink, Outlet, useLocation, useNavigate } from 'react-router-dom';
import {
  Activity,
  AlertTriangle,
  Cpu,
  LayoutDashboard,
  LogOut,
  Menu,
  Radio,
  ShieldCheck,
  SlidersHorizontal,
} from 'lucide-react';
import { useAuth } from '../context/AuthContext';
import { useLiveData } from '../context/LiveDataContext';
import ToastContainer from './ToastContainer';

const PAGE_TITLES = {
  '/dashboard': 'Operations Dashboard',
  '/devices': 'Device Management',
  '/incidents': 'Incident Management',
  '/events': 'Live Events Stream',
  '/rules': 'Rules Management',
  '/simulator': 'Java Device Simulator',
};

export default function Layout() {
  const { user, logout } = useAuth();
  const { wsConnected, activeIncidentCount } = useLiveData();
  const location = useLocation();
  const navigate = useNavigate();
  const [sidebarOpen, setSidebarOpen] = useState(false);

  const initials = (user?.fullName || user?.username || 'OP')
    .split(' ')
    .map((s) => s[0])
    .join('')
    .slice(0, 2)
    .toUpperCase();

  const handleLogout = () => {
    logout();
    navigate('/login');
  };

  const navItems = [
    { to: '/dashboard', label: 'Dashboard', icon: LayoutDashboard },
    { to: '/devices', label: 'Devices', icon: Cpu },
    {
      to: '/incidents',
      label: 'Incidents',
      icon: AlertTriangle,
      badge: activeIncidentCount > 0 ? activeIncidentCount : null,
    },
    { to: '/events', label: 'Live Events', icon: Radio },
    { to: '/rules', label: 'Rules Management', icon: SlidersHorizontal },
  ];

  const closeSidebar = () => setSidebarOpen(false);

  return (
    <div className="app-shell">
      <div className={`sidebar-overlay ${sidebarOpen ? 'open' : ''}`} onClick={closeSidebar} />

      <aside className={`sidebar ${sidebarOpen ? 'open' : ''}`}>
        <div className="sidebar-brand">
          <div className="brand-icon">
            <Activity size={19} strokeWidth={2.4} />
          </div>
          <div>
            <div className="brand-title">DeviceOps</div>
            <div className="brand-subtitle">Operations Platform</div>
          </div>
        </div>

        <nav className="sidebar-nav">
          <div className="nav-section-label">Monitoring</div>
          {navItems.map((item) => {
            const Icon = item.icon;
            return (
              <NavLink
                key={item.to}
                to={item.to}
                onClick={closeSidebar}
                className={({ isActive }) => `nav-link ${isActive ? 'active' : ''}`}
              >
                <Icon size={18} />
                <span>{item.label}</span>
                {item.badge && <span className="nav-badge">{item.badge}</span>}
              </NavLink>
            );
          })}

          <div className="nav-section-label" style={{ marginTop: 10 }}>
            Tools
          </div>
          <NavLink
            to="/simulator"
            onClick={closeSidebar}
            className={({ isActive }) => `nav-link ${isActive ? 'active' : ''}`}
          >
            <ShieldCheck size={18} />
            <span>Device Simulator</span>
          </NavLink>
        </nav>

        <div className="sidebar-footer">
          <div className="user-avatar">{initials}</div>
          <div className="user-meta">
            <div className="user-name">{user?.fullName || user?.username}</div>
            <div className="user-role">{user?.role || 'OPERATOR'}</div>
          </div>
          <button className="btn btn-ghost" title="Sign out" onClick={handleLogout}>
            <LogOut size={16} />
          </button>
        </div>
      </aside>

      <div className="main-area">
        <header className="topbar">
          <div className="topbar-left">
            <button
              className="mobile-menu-btn"
              onClick={() => setSidebarOpen((v) => !v)}
              aria-label="Toggle navigation"
            >
              <Menu size={19} />
            </button>
            <h1 className="topbar-title">{PAGE_TITLES[location.pathname] || 'Device Operations Platform'}</h1>
          </div>

          <div className="topbar-right">
            <span className={`ws-pill ${wsConnected ? 'connected' : 'disconnected'}`}>
              <span className="ws-dot" />
              {wsConnected ? 'Live WebSocket' : 'Reconnecting...'}
            </span>
          </div>
        </header>

        <main className="page-content">
          {!wsConnected && (
            <div
              style={{
                background: '#fffbeb',
                border: '1px solid #fde68a',
                color: '#92400e',
                padding: '8px 14px',
                borderRadius: 8,
                fontSize: '0.84rem',
                marginBottom: 14,
              }}
            >
              Live WebSocket disconnected — attempting automatic reconnect. Displayed metrics will re-sync once restored.
            </div>
          )}
          <Outlet />
        </main>
      </div>

      <ToastContainer />
    </div>
  );
}
