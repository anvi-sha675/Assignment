import { createContext, useCallback, useContext, useEffect, useMemo, useRef, useState, type ReactNode } from 'react';
import { useQueryClient } from '@tanstack/react-query';
import { api, ApiError } from './api';
import type { Me, Role } from './types';

interface AuthState {
  user: Me | null;
  loading: boolean;
  login: (userCode: string, password: string) => Promise<Me>;
  logout: () => Promise<void>;
  refresh: () => Promise<void>;
  setUser: (me: Me) => void;
  hasRole: (...roles: Role[]) => boolean;
  idleWarning: boolean;
  stayActive: () => void;
}

const AuthContext = createContext<AuthState | null>(null);

const SESSION_MS = 15 * 60 * 1000;
const WARN_MS = 13 * 60 * 1000;

export function AuthProvider({ children }: { children: ReactNode }) {
  const [user, setUser] = useState<Me | null>(null);
  const [loading, setLoading] = useState(true);
  const [idleWarning, setIdleWarning] = useState(false);
  const lastActivity = useRef(Date.now());
  const qc = useQueryClient();

  const refresh = useCallback(async () => {
    try {
      setUser((await api.get<Me | undefined>('/api/v1/auth/me')) ?? null);
    } catch (e) {
      if (e instanceof ApiError && e.status === 401) setUser(null);
      else throw e;
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => {
    void refresh();
  }, [refresh]);

  useEffect(() => {
    const onUnauthorized = () => {
      setUser(null);
      qc.clear();
    };
    window.addEventListener('los:unauthorized', onUnauthorized);
    return () => window.removeEventListener('los:unauthorized', onUnauthorized);
  }, [qc]);

  // Idle tracking: warn at 13 minutes, sign out at 15 (the server session also expires at 15).
  useEffect(() => {
    if (!user) return;
    const bump = () => {
      lastActivity.current = Date.now();
    };
    const events = ['mousedown', 'keydown', 'scroll', 'touchstart'];
    events.forEach((e) => window.addEventListener(e, bump, { passive: true }));
    const timer = window.setInterval(() => {
      const idle = Date.now() - lastActivity.current;
      if (idle >= SESSION_MS) {
        setIdleWarning(false);
        setUser(null);
        qc.clear();
      } else {
        setIdleWarning(idle >= WARN_MS);
      }
    }, 15_000);
    return () => {
      events.forEach((e) => window.removeEventListener(e, bump));
      window.clearInterval(timer);
    };
  }, [user, qc]);

  const login = useCallback(
    async (userCode: string, password: string) => {
      const me = await api.post<Me>('/api/v1/auth/login', { userCode, password });
      qc.clear();
      lastActivity.current = Date.now();
      setUser(me);
      return me;
    },
    [qc],
  );

  const logout = useCallback(async () => {
    try {
      await api.post('/api/v1/auth/logout');
    } finally {
      setUser(null);
      qc.clear();
    }
  }, [qc]);

  const stayActive = useCallback(() => {
    lastActivity.current = Date.now();
    setIdleWarning(false);
    void refresh();
  }, [refresh]);

  const value = useMemo<AuthState>(
    () => ({
      user,
      loading,
      login,
      logout,
      refresh,
      setUser,
      hasRole: (...roles: Role[]) => !!user && roles.some((r) => user.roles.includes(r)),
      idleWarning,
      stayActive,
    }),
    [user, loading, login, logout, refresh, idleWarning, stayActive],
  );
  return <AuthContext.Provider value={value}>{children}</AuthContext.Provider>;
}

export function useAuth(): AuthState {
  const ctx = useContext(AuthContext);
  if (!ctx) throw new Error('useAuth outside AuthProvider');
  return ctx;
}
