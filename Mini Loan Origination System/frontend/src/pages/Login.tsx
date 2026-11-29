import { useState } from 'react';
import { useForm } from 'react-hook-form';
import { zodResolver } from '@hookform/resolvers/zod';
import { z } from 'zod';
import { Link, Navigate, useLocation, useNavigate } from 'react-router-dom';
import { Check } from 'lucide-react';
import p from './pages.module.css';
import { PublicShell, usePublicConfig } from '../components/Public';
import { Button, Callout, Field, PageHeader, Panel, TextInput, useToast } from '../components/ui';
import { useAuth } from '../lib/auth';
import { api, ApiError } from '../lib/api';
import { useDocumentTitle } from '../lib/hooks';
import type { Me } from '../lib/types';

const loginSchema = z.object({
  userCode: z.string().trim().min(3, 'Enter your user code').max(30),
  password: z.string().min(1, 'Enter your password').max(72),
});

const ASSURANCES = [
  'Roles decide what you can see and do',
  'Sessions end after 15 minutes of inactivity',
  'Every action is written to the audit log',
];

export function LoginPage() {
  useDocumentTitle('Sign in');
  const { user, login } = useAuth();
  const navigate = useNavigate();
  const location = useLocation();
  const [caps, setCaps] = useState(false);
  const [error, setError] = useState<ApiError | null>(null);
  const config = usePublicConfig();
  const { register, handleSubmit, setValue, formState } = useForm<z.infer<typeof loginSchema>>({ resolver: zodResolver(loginSchema) });

  if (user) return <Navigate to={user.mustChangePassword ? '/change-password' : '/'} replace />;

  const onSubmit = handleSubmit(async (v) => {
    setError(null);
    try {
      const me = await login(v.userCode, v.password);
      const from = (location.state as { from?: string } | null)?.from;
      navigate(me.mustChangePassword ? '/change-password' : from && from !== '/login' ? from : '/', { replace: true });
    } catch (e) {
      setError(e instanceof ApiError ? e : new ApiError(0, null, 'Could not reach the server'));
    }
  });

  const brand = config.data?.brand ?? 'Sanchay LOS';
  return (
    <PublicShell brand={brand} profile={config.data?.profile} actions="signup">
      <div className={p.auth}>
        <section className={p.authAside} aria-label={brand}>
          <div>
            <h1 className={p.authAsideTitle}>The lending desk, under one record.</h1>
            <p className={p.authAsideLead}>
              Sign in to work your queues: applications awaiting capture, cases due for review, credit decisions and
              disbursements ready to release.
            </p>
            <ul className={p.authPoints}>
              {ASSURANCES.map((a) => (
                <li key={a} className={p.authPoint}>
                  <Check size={16} strokeWidth={2.5} aria-hidden="true" />
                  <span>{a}</span>
                </li>
              ))}
            </ul>
          </div>
          <div className={p.authFoot}>
            <span>Personal and Education loans</span>
            <span>Asia/Kolkata</span>
            {config.data && <span className="mono">{config.data.profile.toUpperCase()}</span>}
          </div>
        </section>
        <section className={p.authMain}>
          <form className={p.authForm} onSubmit={onSubmit} noValidate>
            <div>
              <h2 className={p.authTitle}>Sign in</h2>
              <p className={p.authSub}>Use the user code issued by your branch administrator.</p>
            </div>
            {error && (
              <Callout tone="bad" title={error.code === 'ACCOUNT_LOCKED' ? 'Account locked' : error.code === 'RATE_LIMITED' || error.status === 429 ? 'Too many attempts' : 'Sign-in failed'}>
                <span role="alert">{error.message}</span>
              </Callout>
            )}
            <Field label="User code" htmlFor="userCode" error={formState.errors.userCode?.message}>
              <TextInput id="userCode" autoComplete="username" autoCapitalize="characters" spellCheck={false} invalid={!!formState.errors.userCode} {...register('userCode')} />
            </Field>
            <Field label="Password" htmlFor="password" error={formState.errors.password?.message}>
              <TextInput
                id="password"
                type="password"
                autoComplete="current-password"
                invalid={!!formState.errors.password}
                onKeyUp={(e) => setCaps(e.getModifierState('CapsLock'))}
                {...register('password')}
              />
            </Field>
            {caps && <div className={p.capsWarn} role="status">Caps Lock is on.</div>}
            <Button type="submit" variant="primary" busy={formState.isSubmitting} style={{ height: 40, justifyContent: 'center' }}>
              Sign in
            </Button>
            <p className={p.authNote}>Five failed attempts lock the account for 15 minutes. Sessions end after 15 minutes of inactivity.</p>
            <div className={p.authDivide}>
              Need an account?{' '}
              <Link to="/signup" className={p.authLink}>
                Create one
              </Link>{' '}
              — accounts are issued by a branch administrator.
            </div>
            {config.data?.demoUsers && (
              <div className={p.demoBox}>
                <div>
                  <strong style={{ color: 'var(--ink)' }}>Demo profile.</strong> All demo users share the password{' '}
                  <span className="mono" style={{ color: 'var(--ink)' }}>{config.data.demoPassword}</span>
                </div>
                <div className={p.demoUsers}>
                  {config.data.demoUsers.map((u) => (
                    <button
                      key={u.userCode}
                      type="button"
                      className={p.demoUser}
                      title={u.role}
                      onClick={() => {
                        setValue('userCode', u.userCode);
                        setValue('password', config.data?.demoPassword ?? '');
                      }}
                    >
                      {u.userCode}
                    </button>
                  ))}
                </div>
              </div>
            )}
          </form>
        </section>
      </div>
    </PublicShell>
  );
}

const pwSchema = z
  .object({
    currentPassword: z.string().min(1, 'Enter your current password'),
    newPassword: z
      .string()
      .min(10, 'At least 10 characters')
      .max(72)
      .regex(/[A-Z]/, 'Include an upper-case letter')
      .regex(/[a-z]/, 'Include a lower-case letter')
      .regex(/[0-9]/, 'Include a digit')
      .regex(/[^A-Za-z0-9]/, 'Include a symbol'),
    confirm: z.string(),
  })
  .refine((v) => v.newPassword === v.confirm, { message: 'Passwords do not match', path: ['confirm'] });

export function ChangePasswordPage() {
  useDocumentTitle('Change password');
  const { user, setUser, logout } = useAuth();
  const navigate = useNavigate();
  const toast = useToast();
  const [serverError, setServerError] = useState<string | null>(null);
  const { register, handleSubmit, formState, setError } = useForm<z.infer<typeof pwSchema>>({ resolver: zodResolver(pwSchema) });
  const onSubmit = handleSubmit(async (v) => {
    setServerError(null);
    try {
      const me = await api.post<Me>('/api/v1/auth/change-password', { currentPassword: v.currentPassword, newPassword: v.newPassword });
      setUser(me);
      toast('Password changed');
      navigate('/', { replace: true });
    } catch (e) {
      if (e instanceof ApiError) {
        const f = e.fieldMap();
        if (f.currentPassword) setError('currentPassword', { message: f.currentPassword });
        if (f.newPassword) setError('newPassword', { message: f.newPassword });
        if (!f.currentPassword && !f.newPassword) setServerError(e.message);
      }
    }
  });
  return (
    <div style={{ maxWidth: 480, margin: '48px auto', padding: '0 16px' }}>
      <PageHeader eyebrow={user?.userCode} title="Change password" description={user?.mustChangePassword ? 'Your administrator issued a temporary password. Choose your own to continue.' : undefined} />
      <Panel>
        <form onSubmit={onSubmit} noValidate style={{ display: 'flex', flexDirection: 'column', gap: 14 }}>
          {serverError && <Callout tone="bad">{serverError}</Callout>}
          <Field label="Current password" htmlFor="cp" error={formState.errors.currentPassword?.message}>
            <TextInput id="cp" type="password" autoComplete="current-password" {...register('currentPassword')} />
          </Field>
          <Field label="New password" htmlFor="np" error={formState.errors.newPassword?.message} hint="10+ characters with upper and lower case, a digit and a symbol. Must not contain your user code.">
            <TextInput id="np" type="password" autoComplete="new-password" {...register('newPassword')} />
          </Field>
          <Field label="Repeat new password" htmlFor="rp" error={formState.errors.confirm?.message}>
            <TextInput id="rp" type="password" autoComplete="new-password" {...register('confirm')} />
          </Field>
          <div style={{ display: 'flex', gap: 8, justifyContent: 'flex-end' }}>
            <Button onClick={() => void logout().then(() => navigate('/login'))}>Sign out</Button>
            <Button type="submit" variant="primary" busy={formState.isSubmitting}>
              Change password
            </Button>
          </div>
        </form>
      </Panel>
    </div>
  );
}
