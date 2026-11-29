import { useEffect, useMemo, useRef, useState, type FocusEvent as ReactFocusEvent, type KeyboardEvent as ReactKeyboardEvent, type ReactNode } from 'react';
import { Link, NavLink, Outlet, useLocation, useNavigate } from 'react-router-dom';
import { createPortal } from 'react-dom';
import { useQuery } from '@tanstack/react-query';
import {
  ArrowLeftRight,
  BarChart3,
  Bell,
  CalendarClock,
  ChevronDown,
  ChevronRight,
  CircleCheck,
  FileText,
  FlaskConical,
  Gauge,
  House,
  KeyRound,
  ListChecks,
  LogOut,
  MapPin,
  Menu,
  Pin,
  PinOff,
  Search,
  ScrollText,
  ServerCog,
  Settings2,
  Timer,
  User,
  Users,
} from 'lucide-react';
import st from './Layout.module.css';
import { Monogram } from './Brand';
import { Button, Modal, cx } from './ui';
import { useAuth } from '../lib/auth';
import { useDebounced, useMeta } from '../lib/hooks';
import { api } from '../lib/api';
import { formatDate } from '../lib/format';
import type { ApplicationListItem, CustomerListItem, Role, SystemAlert } from '../lib/types';

type NavItem = { to: string; label: string; icon: ReactNode; roles?: Role[]; group: string; countKey?: string; demoOnly?: boolean };

const NAV: NavItem[] = [
  { to: '/', label: 'Dashboard', icon: <House />, group: 'Overview' },
  { to: '/applications', label: 'Applications', icon: <FileText />, group: 'Overview' },
  { to: '/customers', label: 'Customers', icon: <Users />, group: 'Overview' },
  { to: '/review', label: 'Review queue', icon: <ListChecks />, roles: ['REVIEWER', 'AUDITOR', 'ADMIN'], countKey: 'UNDER_REVIEW', group: 'Lending' },
  { to: '/credit', label: 'Credit approval', icon: <CircleCheck />, roles: ['CREDIT_OFFICER', 'AUDITOR', 'ADMIN'], countKey: 'APPROVED', group: 'Lending' },
  { to: '/disbursement', label: 'Disbursements', icon: <ArrowLeftRight />, roles: ['DISBURSEMENT_OFFICER', 'AUDITOR', 'ADMIN'], group: 'Lending' },
  { to: '/core-banking', label: 'Core banking', icon: <ServerCog />, group: 'Operations' },
  { to: '/reports', label: 'Reports', icon: <BarChart3 />, group: 'Operations' },
  { to: '/utilities', label: 'Utilities', icon: <Timer />, group: 'Operations' },
  { to: '/audit', label: 'Audit log', icon: <ScrollText />, roles: ['ADMIN', 'AUDITOR'], group: 'Operations' },
  { to: '/admin', label: 'Administration', icon: <Settings2 />, roles: ['ADMIN', 'AUDITOR'], group: 'Control' },
  { to: '/verification', label: 'Verification', icon: <FlaskConical />, roles: ['ADMIN'], demoOnly: true, group: 'Control' },
];

const EXTRA_CRUMBS: Record<string, string> = { '/change-password': 'Change password', '/applications/new': 'New application' };

const ROLE_LABEL: Record<Role, string> = {
  LOAN_OFFICER: 'Loan officer',
  REVIEWER: 'Reviewer',
  CREDIT_OFFICER: 'Credit officer',
  DISBURSEMENT_OFFICER: 'Disbursement officer',
  AUDITOR: 'Auditor',
  ADMIN: 'Administrator',
};

function initials(name: string) {
  return name
    .split(/\s+/)
    .slice(0, 2)
    .map((p) => p[0])
    .join('')
    .toUpperCase();
}

function crumbFor(pathname: string): { section: NavItem | undefined; leaf: string | undefined } {
  const section = NAV.filter((n) => n.to !== '/' && (pathname === n.to || pathname.startsWith(n.to + '/'))).sort((a, b) => b.to.length - a.to.length)[0];
  if (EXTRA_CRUMBS[pathname]) return { section: pathname.startsWith('/applications') ? section : undefined, leaf: EXTRA_CRUMBS[pathname] };
  if (pathname === '/') return { section: NAV[0], leaf: undefined };
  // each report is a tab of the Reports page, not a detail record
  if (section && pathname !== section.to && section.to !== '/reports') return { section, leaf: 'Details' };
  return { section, leaf: undefined };
}

function useMediaQuery(query: string): boolean {
  const [matches, setMatches] = useState(() => window.matchMedia(query).matches);
  useEffect(() => {
    const mq = window.matchMedia(query);
    const h = () => setMatches(mq.matches);
    mq.addEventListener('change', h);
    return () => mq.removeEventListener('change', h);
  }, [query]);
  return matches;
}

/** Opens the rail while the pointer rests on it or keyboard focus is inside it; small delays stop flicker on fly-overs. */
function useHoverRail() {
  const [hovered, setHovered] = useState(false);
  const [focused, setFocused] = useState(false);
  const timer = useRef<number>();
  useEffect(() => () => window.clearTimeout(timer.current), []);
  const schedule = (value: boolean, delay: number) => {
    window.clearTimeout(timer.current);
    timer.current = window.setTimeout(() => setHovered(value), delay);
  };
  return {
    open: hovered || focused,
    handlers: {
      onMouseEnter: () => schedule(true, 80),
      onMouseLeave: () => schedule(false, 220),
      // mouse clicks also move focus; only keyboard focus (focus-visible) should hold the rail open
      onFocus: (e: ReactFocusEvent<HTMLElement>) => setFocused(e.target.matches(':focus-visible')),
      onBlur: (e: ReactFocusEvent<HTMLElement>) => {
        if (!e.currentTarget.contains(e.relatedTarget as Node | null)) setFocused(false);
      },
      onKeyDown: (e: ReactKeyboardEvent<HTMLElement>) => {
        if (e.key === 'Escape') {
          setFocused(false);
          setHovered(false);
          (document.activeElement as HTMLElement | null)?.blur();
        }
      },
    },
  };
}

export function Layout() {
  const { user, logout, hasRole, idleWarning, stayActive } = useAuth();
  const meta = useMeta();
  const navigate = useNavigate();
  const { pathname } = useLocation();
  const [pinned, setPinned] = useState(() => localStorage.getItem('los.railPinned') === 'yes');
  const narrow = useMediaQuery('(max-width: 900px)');
  const mobile = useMediaQuery('(max-width: 640px)');
  const rail = useHoverRail();
  const keepOpen = pinned && !narrow;
  const [mobileNavOpen, setMobileNavOpen] = useState(false);
  const expanded = keepOpen || rail.open || (mobile && mobileNavOpen);
  const [menuOpen, setMenuOpen] = useState(false);
  const [paletteOpen, setPaletteOpen] = useState(false);
  const dash = useQuery({
    queryKey: ['dashboard'],
    queryFn: () => api.get<{ pipeline: Array<{ status: string; count: number }> }>('/api/v1/dashboard'),
    staleTime: 20_000,
    refetchInterval: 60_000,
  });
  const alerts = useQuery({ queryKey: ['alerts'], queryFn: () => api.get<SystemAlert[]>('/api/v1/alerts'), refetchInterval: 60_000 });
  const openAlerts = (alerts.data ?? []).filter((a) => !a.acknowledgedBy).length;
  const counts = useMemo(() => Object.fromEntries((dash.data?.pipeline ?? []).map((p) => [p.status, p.count])), [dash.data]);

  useEffect(() => {
    localStorage.setItem('los.railPinned', pinned ? 'yes' : 'no');
  }, [pinned]);

  useEffect(() => {
    setMobileNavOpen(false);
  }, [pathname]);

  useEffect(() => {
    const h = (e: KeyboardEvent) => {
      const target = e.target as HTMLElement;
      const typing = ['INPUT', 'TEXTAREA', 'SELECT'].includes(target.tagName);
      if ((e.ctrlKey || e.metaKey) && e.key.toLowerCase() === 'k') {
        e.preventDefault();
        setPaletteOpen(true);
      } else if (e.key === '/' && !typing) {
        e.preventDefault();
        setPaletteOpen(true);
      }
    };
    window.addEventListener('keydown', h);
    return () => window.removeEventListener('keydown', h);
  }, []);

  if (!user) return null;
  const demo = meta.data?.profile === 'demo';
  const bd = meta.data?.businessDate;
  const branch = meta.data?.branches.find((b) => b.branchCode === user.branchCode);
  const primaryRole = user.roles[0] ? ROLE_LABEL[user.roles[0]] : '';
  const crumb = crumbFor(pathname);
  const visible = NAV.filter((n) => (!n.roles || hasRole(...n.roles)) && (!n.demoOnly || demo));
  const groups = [...new Set(visible.map((n) => n.group))];

  return (
    <div className={cx(st.app, expanded && st.appOpen)}>
      <a href="#main" className="visually-hidden">
        Skip to content
      </a>
      {mobile && mobileNavOpen && <div className={st.backdrop} onClick={() => setMobileNavOpen(false)} aria-hidden="true" />}
      <aside className={st.rail} aria-label="Main navigation">
        <div className={cx(st.panel, expanded && st.expanded)} {...(!mobile ? rail.handlers : {})}>
          <Link to="/" className={st.brand} aria-label="Sanchay dashboard">
            <Monogram size={32} />
            <span className={cx(st.fade, st.brandText)}>
              <span className={st.brandName}>{(meta.data?.brand ?? 'Sanchay LOS').replace(/\s*LOS$/, '')}</span>
              <span className={st.brandSub}>Loan origination</span>
            </span>
          </Link>
          <div className={st.branch} title={branch ? `${branch.branchName}, ${branch.city}` : 'All branches'}>
            <MapPin aria-hidden="true" />
            <span className={cx(st.fade, st.branchText)}>
              <span className={st.branchLabel}>Branch</span>
              <span className={st.branchName}>{branch?.branchName ?? 'All branches'}</span>
            </span>
          </div>
          <nav className={st.nav}>
            {groups.map((g) => (
              <div key={g} className={st.navGroup}>
                <div className={cx(st.group, st.fade)}>{g}</div>
                {visible
                  .filter((n) => n.group === g)
                  .map((n) => {
                    const count = n.countKey ? counts[n.countKey] : undefined;
                    return (
                      <NavLink key={n.to} to={n.to} end={n.to === '/'} className={({ isActive }) => cx(st.link, isActive && st.active)} aria-label={count ? `${n.label}, ${count} waiting` : n.label}>
                        {n.icon}
                        <span className={cx(st.fade, st.linkLabel)}>{n.label}</span>
                        {count ? (
                          <span className={st.count} aria-hidden="true">
                            {count}
                          </span>
                        ) : null}
                      </NavLink>
                    );
                  })}
              </div>
            ))}
          </nav>
          <div className={st.railFoot}>
            <div className={st.statusCard}>
              <span className={st.statusIcon} aria-hidden="true">
                <CalendarClock />
              </span>
              <div className={cx(st.fade, st.statusBody)}>
                <div className={st.statusTitle}>Business date {bd ? formatDate(bd.businessDate) : ''}</div>
                <div className={st.statusText}>{bd?.overridden ? `Overridden. System date is ${formatDate(bd.systemDate)}.` : 'Follows today in Asia/Kolkata.'}</div>
                <div className={st.statusRow}>
                  <Link to="/utilities" className={cx(st.corePill, meta.data?.corePushHealthy === false && st.corePillBad)}>
                    <span className={st.coreDot} aria-hidden="true" />
                    {meta.data?.corePushHealthy === false ? 'Core push stalled' : 'Core push live'}
                  </Link>
                  {demo && <span className={st.env}>DEMO</span>}
                </div>
              </div>
            </div>
            {!narrow && (
              <button type="button" className={st.pinBtn} onClick={() => setPinned((v) => !v)} aria-pressed={pinned}>
                {pinned ? <PinOff /> : <Pin />}
                <span className={cx(st.fade, st.linkLabel)}>{pinned ? 'Auto-hide sidebar' : 'Keep sidebar open'}</span>
              </button>
            )}
          </div>
        </div>
      </aside>

      <header className={st.top}>
        <div className={st.topInner}>
          <button type="button" className={st.menuBtn} onClick={() => setMobileNavOpen((v) => !v)} aria-label={mobileNavOpen ? 'Close navigation' : 'Open navigation'} aria-expanded={mobileNavOpen}>
            <Menu />
          </button>
          <nav aria-label="Breadcrumb" className={st.crumbs}>
            <span className={st.crumbRoot}>Workspace</span>
            {crumb.section && (
              <>
                <ChevronRight aria-hidden="true" />
                {crumb.leaf ? (
                  <Link to={crumb.section.to}>{crumb.section.label}</Link>
                ) : (
                  <span className={st.crumbHere} aria-current="page">
                    {crumb.section.label}
                  </span>
                )}
              </>
            )}
            {crumb.leaf && (
              <>
                <ChevronRight aria-hidden="true" />
                <span className={st.crumbHere} aria-current="page">
                  {crumb.leaf}
                </span>
              </>
            )}
          </nav>
          <div className={st.spacer} />
          {bd?.overridden && (
            <Link to={hasRole('ADMIN') ? '/admin?tab=business-date' : '#'} className={st.dateBadge} title={`System date is ${formatDate(bd.systemDate)}`}>
              <CalendarClock />
              Date override
            </Link>
          )}
          <button type="button" className={st.search} onClick={() => setPaletteOpen(true)} aria-label="Search applications and customers">
            <Search />
            <span>Quick search</span>
            <span className={st.kbd}>Ctrl K</span>
          </button>
          <Link to="/utilities?tab=alerts" className={st.iconBtn} aria-label={openAlerts ? `${openAlerts} open alerts` : 'Alerts'} title="Alerts">
            <Bell />
            {openAlerts > 0 && <span className={st.bellDot} aria-hidden="true" />}
          </Link>
          <button type="button" className={st.userChip} onClick={() => setMenuOpen((o) => !o)} aria-haspopup="menu" aria-expanded={menuOpen} aria-label={`Account menu for ${user.fullName}`}>
            <span className={st.avatar} aria-hidden="true">
              {initials(user.fullName)}
            </span>
            <span className={st.userText}>
              <span className={st.userName}>{user.fullName}</span>
              <span className={st.userRole}>{primaryRole}</span>
            </span>
            <ChevronDown className={st.userChev} aria-hidden="true" />
          </button>
          {menuOpen && (
            <UserMenu
              onClose={() => setMenuOpen(false)}
              onLogout={async () => {
                await logout();
                navigate('/login');
              }}
            />
          )}
        </div>
      </header>

      <main className={st.main} id="main">
        <div className={st.content}>
          <Outlet />
        </div>
      </main>

      {paletteOpen && <CommandPalette onClose={() => setPaletteOpen(false)} />}
      {idleWarning && (
        <Modal
          title="Still there?"
          onClose={stayActive}
          footer={
            <>
              <Button onClick={() => void logout().then(() => navigate('/login'))}>Sign out</Button>
              <Button variant="primary" onClick={stayActive} data-autofocus>
                Stay signed in
              </Button>
            </>
          }
        >
          <p>For security, your session ends after 15 minutes without activity. You will be signed out in about two minutes.</p>
        </Modal>
      )}
    </div>
  );
}

function UserMenu({ onClose, onLogout }: { onClose: () => void; onLogout: () => void }) {
  const { user } = useAuth();
  const ref = useRef<HTMLDivElement>(null);
  useEffect(() => {
    const h = (e: MouseEvent) => {
      const t = e.target as Element;
      // the toggle buttons close the menu themselves; closing here too would reopen it on click
      if (ref.current && !ref.current.contains(t) && !t.closest('[aria-haspopup="menu"]')) onClose();
    };
    const k = (e: KeyboardEvent) => e.key === 'Escape' && onClose();
    document.addEventListener('mousedown', h);
    window.addEventListener('keydown', k);
    return () => {
      document.removeEventListener('mousedown', h);
      window.removeEventListener('keydown', k);
    };
  }, [onClose]);
  if (!user) return null;
  return (
    <div className={st.menu} ref={ref} role="menu">
      <div className={st.menuHead}>
        <div style={{ fontWeight: 600 }}>{user.fullName}</div>
        <div className="mono" style={{ fontSize: 12, color: 'var(--muted)' }}>
          {user.userCode}
          {user.branchCode ? ` · ${user.branchCode}` : ''}
        </div>
        <div className={st.chips}>
          {user.roles.map((r) => (
            <span key={r} className={st.chip}>
              {ROLE_LABEL[r]}
            </span>
          ))}
        </div>
      </div>
      <Link to="/change-password" className={st.menuItem} role="menuitem" onClick={onClose}>
        <KeyRound /> Change password
      </Link>
      <button type="button" className={st.menuItem} role="menuitem" onClick={onLogout}>
        <LogOut /> Sign out
      </button>
    </div>
  );
}

const PAGES: Array<{ label: string; to: string; icon: ReactNode }> = [
  { label: 'Dashboard', to: '/', icon: <House /> },
  { label: 'New application', to: '/applications/new', icon: <FileText /> },
  { label: 'Customers', to: '/customers', icon: <Users /> },
  { label: 'Review queue', to: '/review', icon: <ListChecks /> },
  { label: 'Credit approval queue', to: '/credit', icon: <CircleCheck /> },
  { label: 'Disbursement queue', to: '/disbursement', icon: <ArrowLeftRight /> },
  { label: 'Core banking and reconciliation', to: '/core-banking', icon: <ServerCog /> },
  { label: 'Reports', to: '/reports', icon: <BarChart3 /> },
  { label: 'Utilities', to: '/utilities', icon: <Timer /> },
  { label: 'Admin', to: '/admin', icon: <Settings2 /> },
  { label: 'Audit log', to: '/audit', icon: <ScrollText /> },
  { label: 'EMI and FOIR calculator', to: '/applications/new', icon: <Gauge /> },
];

function CommandPalette({ onClose }: { onClose: () => void }) {
  const [q, setQ] = useState('');
  const [active, setActive] = useState(0);
  const navigate = useNavigate();
  const dq = useDebounced(q.trim(), 200);
  const results = useQuery({
    queryKey: ['palette', dq],
    queryFn: () => api.get<{ customers: CustomerListItem[]; applications: ApplicationListItem[] }>(`/api/v1/search?q=${encodeURIComponent(dq)}`),
    enabled: dq.length >= 2,
  });
  const items = useMemo(() => {
    const out: Array<{ group: string; label: string; meta?: string; to: string; icon: ReactNode }> = [];
    (results.data?.applications ?? []).forEach((a) => out.push({ group: 'Applications', label: a.applicationNumber, meta: `${a.customerName} · ${a.statusLabel}`, to: `/applications/${a.id}`, icon: <FileText /> }));
    (results.data?.customers ?? []).forEach((c) => out.push({ group: 'Customers', label: `${c.fullName}`, meta: `${c.customerCode} · ${c.mobileMasked}`, to: `/customers/${c.id}`, icon: <User /> }));
    PAGES.filter((p) => !q || p.label.toLowerCase().includes(q.toLowerCase())).forEach((p) => out.push({ group: 'Go to', label: p.label, to: p.to, icon: p.icon }));
    return out;
  }, [results.data, q]);

  useEffect(() => setActive(0), [dq]);
  const go = (to: string) => {
    onClose();
    navigate(to);
  };
  let group = '';
  return createPortal(
    <div className="palette-backdrop" style={{ position: 'fixed', inset: 0, background: 'rgba(17,17,17,.36)', zIndex: 60, display: 'flex', justifyContent: 'center', alignItems: 'flex-start', padding: '12vh 16px 16px' }} onMouseDown={(e) => e.target === e.currentTarget && onClose()}>
      <div className={st.palette} role="dialog" aria-modal="true" aria-label="Search and jump">
        <input
          className={st.paletteInput}
          autoFocus
          placeholder="Customer ID, name, mobile, application number, or a page"
          value={q}
          onChange={(e) => setQ(e.target.value)}
          aria-label="Search"
          onKeyDown={(e) => {
            if (e.key === 'Escape') onClose();
            if (e.key === 'ArrowDown') {
              e.preventDefault();
              setActive((a) => Math.min(items.length - 1, a + 1));
            }
            if (e.key === 'ArrowUp') {
              e.preventDefault();
              setActive((a) => Math.max(0, a - 1));
            }
            if (e.key === 'Enter' && items[active]) go(items[active].to);
          }}
        />
        <div className={st.paletteList} role="listbox">
          {dq.length >= 2 && results.isFetching && <div className={st.paletteGroup}>{'Searching…'}</div>}
          {items.map((it, i) => {
            const header = it.group !== group ? it.group : null;
            group = it.group;
            return (
              <div key={`${it.group}-${it.to}-${it.label}`}>
                {header && <div className={st.paletteGroup}>{header}</div>}
                <button type="button" role="option" aria-selected={i === active} className={cx(st.paletteItem, i === active && st.paletteActive)} onMouseEnter={() => setActive(i)} onClick={() => go(it.to)}>
                  {it.icon}
                  <span className={it.group === 'Applications' ? 'mono' : undefined}>{it.label}</span>
                  {it.meta && <span className={st.paletteMeta}>{it.meta}</span>}
                </button>
              </div>
            );
          })}
        </div>
      </div>
    </div>,
    document.body,
  );
}
