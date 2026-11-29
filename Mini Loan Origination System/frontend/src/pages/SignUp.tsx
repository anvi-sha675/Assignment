import { useState } from 'react';
import { Link, useNavigate } from 'react-router-dom';
import { useMutation } from '@tanstack/react-query';
import { ShieldCheck } from 'lucide-react';
import p from './pages.module.css';
import { PublicShell, usePublicConfig } from '../components/Public';
import { Button, Callout, Field, Select, TextInput, cx, useToast } from '../components/ui';
import { useAuth } from '../lib/auth';
import { api, ApiError } from '../lib/api';
import { useDocumentTitle, useMeta } from '../lib/hooks';
import type { Role } from '../lib/types';

const ROLES: Array<[Role, string]> = [
  ['LOAN_OFFICER', 'Loan officer'],
  ['REVIEWER', 'Reviewer'],
  ['CREDIT_OFFICER', 'Credit officer'],
  ['DISBURSEMENT_OFFICER', 'Disbursement officer'],
  ['AUDITOR', 'Auditor'],
  ['ADMIN', 'Administrator'],
];

function passwordProblem(v: string): string | null {
  if (v.length < 10) return 'At least 10 characters';
  if (!/[A-Z]/.test(v)) return 'Include an upper-case letter';
  if (!/[a-z]/.test(v)) return 'Include a lower-case letter';
  if (!/[0-9]/.test(v)) return 'Include a digit';
  if (!/[^A-Za-z0-9]/.test(v)) return 'Include a symbol';
  return null;
}

/**
 * Account creation. Accounts in a lending system are issued, not self-claimed, so this
 * page only creates an account for a signed-in administrator; it posts to the same
 * endpoint the Administration screen uses. A visitor who is not an administrator is told
 * who can issue them an account.
 */
export function SignUpPage() {
  useDocumentTitle('Create an account');
  const { user, hasRole } = useAuth();
  const config = usePublicConfig();
  const brand = config.data?.brand ?? 'Sanchay LOS';
  const isAdmin = !!user && hasRole('ADMIN');

  return (
    <PublicShell brand={brand} profile={config.data?.profile} actions={user ? 'none' : 'signin'}>
      <div className={p.auth}>
        <section className={p.authAside} aria-label={brand}>
          <div>
            <h1 className={p.authAsideTitle}>Accounts are issued, not claimed.</h1>
            <p className={p.authAsideLead}>
              Lending roles carry authority over other people's money, so an administrator creates each account and sets
              the roles it may act under. The new user chooses their own password at first sign-in.
            </p>
            <ul className={p.authPoints}>
              <li className={p.authPoint}>
                <ShieldCheck size={16} strokeWidth={2.5} aria-hidden="true" />
                <span>Separation of duties is enforced by role</span>
              </li>
              <li className={p.authPoint}>
                <ShieldCheck size={16} strokeWidth={2.5} aria-hidden="true" />
                <span>The temporary password must be changed at first sign-in</span>
              </li>
              <li className={p.authPoint}>
                <ShieldCheck size={16} strokeWidth={2.5} aria-hidden="true" />
                <span>Account creation is recorded in the audit log</span>
              </li>
            </ul>
          </div>
          <div className={p.authFoot}>
            <span>Administration · Users and roles</span>
          </div>
        </section>
        <section className={p.authMain}>{isAdmin ? <CreateAccountForm /> : <NotAnAdmin signedIn={!!user} />}</section>
      </div>
    </PublicShell>
  );
}

function NotAnAdmin({ signedIn }: { signedIn: boolean }) {
  return (
    <div className={p.authForm}>
      <div>
        <h2 className={p.authTitle}>Create an account</h2>
        <p className={p.authSub}>
          {signedIn
            ? 'Your account does not carry the administrator role, so it cannot create users.'
            : 'Self-registration is not available in a lending system. Your branch administrator issues the account and the roles it may act under.'}
        </p>
      </div>
      {signedIn ? (
        <p className={p.authNote}>
          To give a colleague an account, ask an administrator. They can create it from this page or from Administration →
          Users and roles inside the console.
        </p>
      ) : (
        <>
          <Callout tone="info" title="How to get an account">
            Ask your branch administrator to create one for you. They will give you a user code and a temporary password,
            which you replace with your own the first time you sign in.
          </Callout>
          <p className={p.authNote}>
            An administrator can create the account from this page after signing in, or from Administration → Users and
            roles inside the console.
          </p>
        </>
      )}
      <div className={p.authDivide}>
        {signedIn ? (
          <>
            Go back to the{' '}
            <Link to="/" className={p.authLink}>
              console
            </Link>
            .
          </>
        ) : (
          <>
            Already have an account?{' '}
            <Link to="/login" className={p.authLink}>
              Sign in
            </Link>
            .
          </>
        )}
      </div>
    </div>
  );
}

function CreateAccountForm() {
  const toast = useToast();
  const navigate = useNavigate();
  const meta = useMeta();
  const [userCode, setUserCode] = useState('');
  const [fullName, setFullName] = useState('');
  const [branchCode, setBranchCode] = useState('BR001');
  const [roles, setRoles] = useState<Role[]>(['LOAN_OFFICER']);
  const [temporaryPassword, setTemporaryPassword] = useState('');
  const [confirm, setConfirm] = useState('');
  const [touched, setTouched] = useState(false);
  const [error, setError] = useState<ApiError | null>(null);

  const pwProblem = temporaryPassword ? passwordProblem(temporaryPassword) : 'Set a temporary password';
  const mismatch = confirm.length > 0 && confirm !== temporaryPassword;
  const codeProblem = userCode.trim().length < 3 ? 'At least 3 characters' : null;
  const nameProblem = fullName.trim().length < 2 ? 'Enter the full name' : null;
  const rolesProblem = roles.length === 0 ? 'Choose at least one role' : null;
  const canSubmit = !pwProblem && !mismatch && !codeProblem && !nameProblem && !rolesProblem && confirm === temporaryPassword;

  const fieldErrors = error?.fieldMap() ?? {};

  const create = useMutation({
    mutationFn: () =>
      api.post('/api/v1/admin/users', {
        userCode: userCode.trim().toUpperCase(),
        fullName: fullName.trim(),
        branchCode: branchCode || null,
        roles,
        temporaryPassword,
      }),
    onSuccess: () => {
      toast(`Created ${userCode.trim().toUpperCase()}; they must change the password at first sign-in`);
      navigate('/admin?tab=users', { replace: true });
    },
    onError: (e) => setError(e instanceof ApiError ? e : new ApiError(0, null, 'Could not reach the server')),
  });

  const toggleRole = (r: Role) => setRoles((cur) => (cur.includes(r) ? cur.filter((x) => x !== r) : [...cur, r]));

  return (
    <form
      className={cx(p.authForm, p.authFormWide)}
      noValidate
      onSubmit={(e) => {
        e.preventDefault();
        setTouched(true);
        setError(null);
        if (canSubmit) create.mutate();
      }}
    >
      <div>
        <h2 className={p.authTitle}>Create an account</h2>
        <p className={p.authSub}>
          The new user signs in with this user code and temporary password, then chooses their own password before they
          can do anything else.
        </p>
      </div>
      {error && (
        <Callout tone="bad" title="Could not create the account">
          <span role="alert">{error.message}</span>
        </Callout>
      )}
      <div className={p.authRow}>
        <Field label="User code" htmlFor="su-code" error={(touched && codeProblem) || fieldErrors.userCode || undefined} hint="Shown on every action, e.g. LO.ANITA">
          <TextInput
            id="su-code"
            value={userCode}
            autoCapitalize="characters"
            spellCheck={false}
            invalid={!!((touched && codeProblem) || fieldErrors.userCode)}
            onChange={(e) => setUserCode(e.target.value.toUpperCase())}
          />
        </Field>
        <Field label="Full name" htmlFor="su-name" error={(touched && nameProblem) || fieldErrors.fullName || undefined}>
          <TextInput id="su-name" value={fullName} invalid={!!((touched && nameProblem) || fieldErrors.fullName)} onChange={(e) => setFullName(e.target.value)} />
        </Field>
      </div>
      <Field label="Branch" htmlFor="su-branch" error={fieldErrors.branchCode}>
        <Select id="su-branch" value={branchCode} onChange={(e) => setBranchCode(e.target.value)}>
          <option value="">None</option>
          {meta.data?.branches.map((b) => (
            <option key={b.branchCode} value={b.branchCode}>
              {b.branchCode} — {b.branchName}
            </option>
          ))}
        </Select>
      </Field>
      <Field label="Roles" error={(touched && rolesProblem) || fieldErrors.roles || undefined} hint="A reviewer cannot approve an application they submitted themselves">
        <div className={p.roleGrid}>
          {ROLES.map(([value, label]) => (
            <label key={value} className={cx(p.roleBox, roles.includes(value) && p.roleBoxOn)}>
              <input type="checkbox" checked={roles.includes(value)} onChange={() => toggleRole(value)} />
              <span>{label}</span>
            </label>
          ))}
        </div>
      </Field>
      <div className={p.authRow}>
        <Field label="Temporary password" htmlFor="su-pw" error={(touched && pwProblem) || fieldErrors.temporaryPassword || undefined} hint="10+ characters with upper and lower case, a digit and a symbol">
          <TextInput id="su-pw" type="password" autoComplete="new-password" value={temporaryPassword} invalid={!!(touched && pwProblem)} onChange={(e) => setTemporaryPassword(e.target.value)} />
        </Field>
        <Field label="Repeat password" htmlFor="su-pw2" error={mismatch ? 'Passwords do not match' : undefined}>
          <TextInput id="su-pw2" type="password" autoComplete="new-password" value={confirm} invalid={mismatch} onChange={(e) => setConfirm(e.target.value)} />
        </Field>
      </div>
      <Button type="submit" variant="primary" busy={create.isPending} style={{ height: 40, justifyContent: 'center' }}>
        Create account
      </Button>
      <p className={p.authNote}>Give the user code and temporary password to the new user over a channel you trust.</p>
      <div className={p.authDivide}>
        Managing several users? Use{' '}
        <Link to="/admin?tab=users" className={p.authLink}>
          Administration → Users and roles
        </Link>
        .
      </div>
    </form>
  );
}
