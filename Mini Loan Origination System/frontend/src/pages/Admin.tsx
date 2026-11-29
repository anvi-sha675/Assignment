import { useState } from 'react';
import { useSearchParams } from 'react-router-dom';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { AlertTriangle, Plus, RotateCcw } from 'lucide-react';
import p from './pages.module.css';
import { AmountInput, Badge, Button, Callout, Checkbox, DataTable, Drawer, EmptyState, Field, Modal, PageHeader, Panel, Select, Tabs, TextArea, TextInput, ui, useToast } from '../components/ui';
import { DateInput } from '../components/DateInput';
import { api, ApiError } from '../lib/api';
import { useAuth } from '../lib/auth';
import { formatDate, formatDateTime, formatIndian, rupees } from '../lib/format';
import { useDocumentTitle, useMeta } from '../lib/hooks';
import type { Product, ProductRules, Role } from '../lib/types';

type TabKey = 'rules' | 'business-date' | 'users' | 'branches' | 'fault';

export function AdminPage() {
  useDocumentTitle('Admin');
  const meta = useMeta();
  const [params, setParams] = useSearchParams();
  const tab = (params.get('tab') as TabKey) || 'rules';
  const demo = meta.data?.profile === 'demo';
  return (
    <>
      <PageHeader eyebrow="Control" title="Administration" description="Every change here is validated, versioned where it applies, and written to the audit log with your user code." />
      <Tabs<TabKey>
        active={tab}
        onChange={(t) => setParams({ tab: t }, { replace: true })}
        tabs={[
          { key: 'rules', label: 'Product rules' },
          { key: 'business-date', label: 'Business date' },
          { key: 'users', label: 'Users and roles' },
          { key: 'branches', label: 'Branches' },
          ...(demo ? [{ key: 'fault' as TabKey, label: 'Fault injection' }] : []),
        ]}
      />
      {tab === 'rules' && <ProductRulesAdmin />}
      {tab === 'business-date' && <BusinessDateAdmin />}
      {tab === 'users' && <UsersAdmin />}
      {tab === 'branches' && <BranchesAdmin />}
      {tab === 'fault' && demo && <FaultInjectionAdmin />}
    </>
  );
}

const RULE_FIELDS: Array<{ key: keyof ProductRules; label: string; kind: 'money' | 'int' | 'pct' | 'bool' }> = [
  { key: 'minAmount', label: 'Minimum amount', kind: 'money' },
  { key: 'maxAmount', label: 'Maximum amount', kind: 'money' },
  { key: 'minTenureMonths', label: 'Minimum tenure (months)', kind: 'int' },
  { key: 'maxTenureMonths', label: 'Maximum tenure (months)', kind: 'int' },
  { key: 'minMonthlyIncome', label: 'Minimum monthly income', kind: 'money' },
  { key: 'annualInterestRate', label: 'Interest rate (% p.a.)', kind: 'pct' },
  { key: 'maxFoirPercent', label: 'Maximum FOIR (%)', kind: 'pct' },
  { key: 'coBorrowerAllowed', label: 'Co-borrower allowed', kind: 'bool' },
  { key: 'minAgeYears', label: 'Minimum age (years)', kind: 'int' },
  { key: 'maxAgeYears', label: 'Maximum age (years)', kind: 'int' },
];

function show(kind: string, v: unknown) {
  if (kind === 'money') return rupees(String(v));
  if (kind === 'pct') return `${formatIndian(String(v), 3).replace(/0+$/, '').replace(/\.$/, '')}%`;
  if (kind === 'bool') return v ? 'Yes' : 'No';
  return String(v);
}

function ProductRulesAdmin() {
  const { hasRole } = useAuth();
  const q = useQuery({ queryKey: ['product-config'], queryFn: () => api.get<{ current: Record<Product, ProductRules>; history: Record<Product, ProductRules[]> }>('/api/v1/admin/product-config') });
  const [editing, setEditing] = useState<ProductRules | null>(null);
  if (!q.data) return <Panel title="Product rules">{q.error ? <Callout tone="bad">{(q.error as Error).message}</Callout> : 'Loading…'}</Panel>;
  return (
    <div className={ui.stack}>
      <div className={p.twoCol}>
        {(Object.values(q.data.current) as ProductRules[]).map((r) => (
          <Panel key={r.product} title={`${r.product === 'PERSONAL' ? 'Personal' : 'Education'} loan`} sub={`Version ${r.versionNo}, effective ${formatDateTime(r.effectiveFrom)} by ${r.changedBy}`} actions={hasRole('ADMIN') && <Button size="sm" onClick={() => setEditing(r)}>Edit rules</Button>} flush>
            <DataTable
              rows={RULE_FIELDS}
              rowKey={(f) => f.key}
              columns={[
                { key: 'l', header: 'Rule', render: (f) => f.label },
                { key: 'v', header: 'Current value', align: 'right', render: (f) => <span className="mono">{show(f.kind, r[f.key])}</span> },
              ]}
            />
          </Panel>
        ))}
      </div>
      <Panel title="Version history" sub="Submitted applications keep the version they were assessed with" flush>
        <DataTable
          rows={[...q.data.history.PERSONAL, ...q.data.history.EDUCATION].sort((a, b) => b.changedAt.localeCompare(a.changedAt))}
          rowKey={(r) => `${r.product}-${r.versionNo}`}
          columns={[
            { key: 'p', header: 'Product', render: (r) => r.product },
            { key: 'v', header: 'Version', align: 'right', render: (r) => <span className="mono">v{r.versionNo}</span> },
            { key: 'a', header: 'Amount range', render: (r) => <span className="mono">{rupees(r.minAmount)} {'–'} {rupees(r.maxAmount)}</span> },
            { key: 't', header: 'Tenure', render: (r) => `${r.minTenureMonths}–${r.maxTenureMonths}` },
            { key: 'r', header: 'Rate', align: 'right', render: (r) => <span className="mono">{show('pct', r.annualInterestRate)}</span> },
            { key: 'w', header: 'Changed', render: (r) => `${formatDateTime(r.changedAt, false)} by ${r.changedBy}` },
            { key: 'why', header: 'Reason', render: (r) => <span className={ui.small}>{r.changeReason}</span> },
          ]}
        />
      </Panel>
      {editing && <RulesEditor current={editing} onClose={() => setEditing(null)} />}
    </div>
  );
}

function RulesEditor({ current, onClose }: { current: ProductRules; onClose: () => void }) {
  const qc = useQueryClient();
  const toast = useToast();
  const [v, setV] = useState<Record<string, string | boolean>>(() => Object.fromEntries(RULE_FIELDS.map((f) => [f.key, f.kind === 'bool' ? (current[f.key] as boolean) : String(current[f.key])])));
  const [reason, setReason] = useState('');
  const [errors, setErrors] = useState<Record<string, string>>({});
  const [confirming, setConfirming] = useState(false);
  const changed = RULE_FIELDS.filter((f) => (f.kind === 'bool' ? v[f.key] !== current[f.key] : Number(v[f.key]) !== Number(current[f.key])));
  const localErrors = () => {
    const e: Record<string, string> = {};
    if (Number(v.minAmount) > Number(v.maxAmount)) e.maxAmount = 'Maximum must be at least the minimum';
    if (Number(v.minTenureMonths) > Number(v.maxTenureMonths)) e.maxTenureMonths = 'Maximum must be at least the minimum';
    if (Number(v.minAgeYears) > Number(v.maxAgeYears)) e.maxAgeYears = 'Maximum must be at least the minimum';
    if (reason.trim().length < 10) e.changeReason = 'Explain the change (at least 10 characters)';
    return e;
  };
  const save = useMutation({
    mutationFn: () =>
      api.put<ProductRules>(`/api/v1/admin/product-config/${current.product}`, {
        ...Object.fromEntries(RULE_FIELDS.map((f) => [f.key, f.kind === 'int' ? Number(v[f.key]) : v[f.key]])),
        changeReason: reason.trim(),
      }),
    onSuccess: (r) => {
      toast(`${r.product} rules v${r.versionNo} are now in force`);
      void qc.invalidateQueries();
      onClose();
    },
    onError: (e) => {
      setConfirming(false);
      if (e instanceof ApiError) setErrors({ ...e.fieldMap(), _: e.message });
    },
  });
  return (
    <Drawer
      title={`Edit ${current.product} rules`}
      onClose={onClose}
      footer={
        <>
          <Button onClick={onClose}>Cancel</Button>
          <Button
            variant="primary"
            disabled={changed.length === 0}
            onClick={() => {
              const e = localErrors();
              setErrors(e);
              if (!Object.keys(e).length) setConfirming(true);
            }}
          >
            Review {changed.length} change(s)
          </Button>
        </>
      }
    >
      <div className={ui.stack}>
        {errors._ && <Callout tone="bad">{errors._}</Callout>}
        <div className={ui.grid2}>
          {RULE_FIELDS.map((f) =>
            f.kind === 'bool' ? (
              <div key={f.key} className={ui.span2}>
                <Checkbox id={`rf-${f.key}`} label={f.label} checked={!!v[f.key]} onChange={(x) => setV({ ...v, [f.key]: x })} />
              </div>
            ) : (
              <Field key={f.key} label={f.label} htmlFor={`rf-${f.key}`} error={errors[f.key]}>
                {f.kind === 'money' ? (
                  <AmountInput id={`rf-${f.key}`} value={String(v[f.key])} invalid={!!errors[f.key]} onChange={(raw) => setV({ ...v, [f.key]: raw })} />
                ) : (
                  <TextInput id={`rf-${f.key}`} className="mono" inputMode="decimal" value={String(v[f.key])} invalid={!!errors[f.key]} onChange={(e) => setV({ ...v, [f.key]: e.target.value.replace(f.kind === 'int' ? /[^\d]/g : /[^\d.]/g, '') })} />
                )}
              </Field>
            ),
          )}
        </div>
        <Field label="Reason for the change" htmlFor="rf-reason" error={errors.changeReason} hint="Recorded with the new version and in the audit log">
          <TextArea id="rf-reason" value={reason} onChange={(e) => setReason(e.target.value)} maxLength={300} />
        </Field>
      </div>
      {confirming && (
        <Modal
          title="Confirm new version"
          wide
          onClose={() => setConfirming(false)}
          footer={
            <>
              <Button onClick={() => setConfirming(false)}>Back</Button>
              <Button variant="primary" busy={save.isPending} onClick={() => save.mutate()}>
                Publish v{current.versionNo + 1}
              </Button>
            </>
          }
        >
          <p>New submissions use these values immediately. Applications already submitted keep their snapshot.</p>
          <DataTable
            rows={changed}
            rowKey={(f) => f.key}
            columns={[
              { key: 'l', header: 'Rule', render: (f) => f.label },
              { key: 'o', header: 'Current', align: 'right', render: (f) => <span className={`${p.diff} ${p.diffOld}`}>{show(f.kind, current[f.key])}</span> },
              { key: 'n', header: 'New', align: 'right', render: (f) => <span className={`${p.diff} ${p.diffNew}`}>{show(f.kind, f.kind === 'bool' ? v[f.key] : v[f.key])}</span> },
            ]}
          />
          <p className={ui.small}>Reason: {reason}</p>
        </Modal>
      )}
    </Drawer>
  );
}

function BusinessDateAdmin() {
  const meta = useMeta();
  const { hasRole } = useAuth();
  const qc = useQueryClient();
  const toast = useToast();
  const bd = meta.data?.businessDate;
  const [date, setDate] = useState('');
  const [error, setError] = useState<string | null>(null);
  const set = useMutation({
    mutationFn: () => api.put<{ businessDate: string }>('/api/v1/admin/business-date', { businessDate: date }),
    onSuccess: (r) => {
      toast(`Business date set to ${formatDate(r.businessDate)}`);
      void qc.invalidateQueries();
    },
    onError: (e) => setError(e instanceof ApiError ? Object.values(e.fieldMap())[0] ?? e.message : 'Failed'),
  });
  const reset = useMutation({
    mutationFn: () => api.del<{ businessDate: string }>('/api/v1/admin/business-date'),
    onSuccess: (r) => {
      toast(`Business date follows today again (${formatDate(r.businessDate)})`);
      void qc.invalidateQueries();
    },
  });
  return (
    <div className={p.twoCol}>
      <Panel title="Business date" sub="Age, overdue days, timestamps and CSV names all use the business date">
        {bd && (
          <div className={ui.stack}>
            <div>
              <div className={ui.small + ' ' + ui.muted}>Current business date</div>
              <div style={{ fontFamily: 'var(--font-display)', fontSize: 28 }}>{formatDate(bd.businessDate)}</div>
              <div className={ui.small}>
                {bd.overridden ? <Badge tone="warn">override</Badge> : <Badge tone="ok">follows today</Badge>} System date (Asia/Kolkata): {formatDate(bd.systemDate)}
              </div>
            </div>
            {hasRole('ADMIN') && (
              <>
                <Callout title="Use with care">
                  <span className={ui.small}>Changing the business date affects age checks, overdue calculations and every timestamp written from now on. The change is audited.</span>
                </Callout>
                <div className={ui.row} style={{ alignItems: 'flex-end', gap: 10 }}>
                  <Field label="Set business date" htmlFor="bd-date">
                    <DateInput id="bd-date" value={date} onChange={(v) => setDate(v)} />
                  </Field>
                  <Button variant="dark" disabled={!date} busy={set.isPending} onClick={() => set.mutate()}>
                    Set date
                  </Button>
                  <Button icon={<RotateCcw />} disabled={!bd.overridden} busy={reset.isPending} onClick={() => reset.mutate()}>
                    Reset to today
                  </Button>
                </div>
                {error && <Callout tone="bad">{error}</Callout>}
              </>
            )}
          </div>
        )}
      </Panel>
      <Panel title="How it is used">
        <ul style={{ margin: 0, paddingLeft: 18, fontSize: 13, lineHeight: 1.7 }}>
          <li>Age = completed years between date of birth and the business date at submission.</li>
          <li>Days waiting = calendar days from the submission date to the business date; more than {meta.data?.overdueThresholdDays ?? 2} is overdue.</li>
          <li>Business timestamps are the business date plus the current IST wall-clock time.</li>
          <li>Security events (sign-in, lockout, audit) always use the real clock.</li>
        </ul>
      </Panel>
    </div>
  );
}

interface UserRow {
  userCode: string;
  fullName: string;
  branchCode: string | null;
  roles: Role[];
  active: boolean;
  mustChangePassword: boolean;
  failedAttempts: number;
  lockedUntil: string | null;
  lastLoginAt: string | null;
  version: number;
}
const ROLES: Role[] = ['LOAN_OFFICER', 'REVIEWER', 'CREDIT_OFFICER', 'DISBURSEMENT_OFFICER', 'AUDITOR', 'ADMIN'];

function UsersAdmin() {
  const { hasRole } = useAuth();
  const q = useQuery({ queryKey: ['users'], queryFn: () => api.get<UserRow[]>('/api/v1/admin/users') });
  const [editing, setEditing] = useState<UserRow | 'new' | null>(null);
  return (
    <Panel title="Users and roles" sub="Maker-checker is enforced per application on top of these roles" actions={hasRole('ADMIN') && <Button size="sm" icon={<Plus />} onClick={() => setEditing('new')}>New user</Button>} flush>
      <DataTable
        rows={q.data}
        loading={q.isLoading}
        error={q.error}
        rowKey={(u) => u.userCode}
        onRowClick={hasRole('ADMIN') ? (u) => setEditing(u) : undefined}
        columns={[
          { key: 'c', header: 'User code', render: (u) => <span className="mono">{u.userCode}</span> },
          { key: 'n', header: 'Name', render: (u) => u.fullName },
          { key: 'b', header: 'Branch', render: (u) => u.branchCode ?? '—' },
          { key: 'r', header: 'Roles', render: (u) => <span className={ui.row} style={{ flexWrap: 'wrap', gap: 4 }}>{u.roles.map((r) => <Badge key={r}>{r.replace('_', ' ').toLowerCase()}</Badge>)}</span> },
          { key: 's', header: 'Status', render: (u) => (!u.active ? <Badge tone="bad">disabled</Badge> : u.lockedUntil ? <Badge tone="bad">locked</Badge> : u.mustChangePassword ? <Badge tone="warn">must change password</Badge> : <Badge tone="ok">active</Badge>) },
          { key: 'l', header: 'Last sign-in', render: (u) => formatDateTime(u.lastLoginAt, false) },
        ]}
      />
      {editing && <UserEditor user={editing === 'new' ? null : editing} onClose={() => setEditing(null)} />}
    </Panel>
  );
}

function UserEditor({ user, onClose }: { user: UserRow | null; onClose: () => void }) {
  const qc = useQueryClient();
  const toast = useToast();
  const meta = useMeta();
  const [code, setCode] = useState(user?.userCode ?? '');
  const [name, setName] = useState(user?.fullName ?? '');
  const [branch, setBranch] = useState(user?.branchCode ?? '');
  const [roles, setRoles] = useState<Role[]>(user?.roles ?? []);
  const [active, setActive] = useState(user?.active ?? true);
  const [temp, setTemp] = useState('');
  const [error, setError] = useState<string | null>(null);
  const save = useMutation({
    mutationFn: () =>
      user
        ? api.put(`/api/v1/admin/users/${user.userCode}`, { fullName: name, branchCode: branch || null, roles, active, version: user.version })
        : api.post('/api/v1/admin/users', { userCode: code, fullName: name, branchCode: branch || null, roles, temporaryPassword: temp }),
    onSuccess: () => {
      toast(user ? `Saved ${user.userCode}` : `Created ${code.toUpperCase()}; they must change the password at first sign-in`);
      void qc.invalidateQueries({ queryKey: ['users'] });
      onClose();
    },
    onError: (e) => setError(e instanceof ApiError ? [e.message, ...Object.values(e.fieldMap())].join(' ') : 'Failed'),
  });
  const reset = useMutation({
    mutationFn: () => api.post(`/api/v1/admin/users/${user?.userCode}/reset-password`, { temporaryPassword: temp }),
    onSuccess: () => {
      toast('Temporary password set; the user must change it at next sign-in');
      void qc.invalidateQueries({ queryKey: ['users'] });
      onClose();
    },
    onError: (e) => setError(e instanceof ApiError ? [e.message, ...Object.values(e.fieldMap())].join(' ') : 'Failed'),
  });
  return (
    <Drawer
      title={user ? `Edit ${user.userCode}` : 'New user'}
      onClose={onClose}
      footer={
        <>
          <Button onClick={onClose}>Cancel</Button>
          {user && <Button disabled={temp.length < 10} busy={reset.isPending} onClick={() => reset.mutate()}>Reset password</Button>}
          <Button variant="primary" busy={save.isPending} disabled={!name || roles.length === 0 || (!user && (!code || temp.length < 10))} onClick={() => save.mutate()}>
            {user ? 'Save' : 'Create user'}
          </Button>
        </>
      }
    >
      <div className={ui.stack}>
        {error && <Callout tone="bad">{error}</Callout>}
        {!user && (
          <Field label="User code" htmlFor="u-code" hint="e.g. LO.PRIYA (letters, digits, . _ -)">
            <TextInput id="u-code" className="mono" value={code} onChange={(e) => setCode(e.target.value.toUpperCase())} />
          </Field>
        )}
        <Field label="Full name" htmlFor="u-name">
          <TextInput id="u-name" value={name} onChange={(e) => setName(e.target.value)} />
        </Field>
        <Field label="Branch" htmlFor="u-branch">
          <Select id="u-branch" value={branch} onChange={(e) => setBranch(e.target.value)}>
            <option value="">None</option>
            {meta.data?.branches.map((b) => <option key={b.branchCode} value={b.branchCode}>{b.branchCode} {b.branchName}</option>)}
          </Select>
        </Field>
        <fieldset style={{ border: '1px solid var(--line)', borderRadius: 6, padding: '10px 12px' }}>
          <legend className={ui.small} style={{ fontWeight: 600 }}>Roles</legend>
          <div className={ui.grid2}>
            {ROLES.map((r) => (
              <Checkbox key={r} id={`role-${r}`} label={r.replace('_', ' ').toLowerCase()} checked={roles.includes(r)} onChange={(x) => setRoles(x ? [...roles, r] : roles.filter((y) => y !== r))} />
            ))}
          </div>
        </fieldset>
        {user && <Checkbox id="u-active" label="Account active" checked={active} onChange={setActive} />}
        <Field label={user ? 'Temporary password (to reset)' : 'Temporary password'} htmlFor="u-temp" hint="10+ characters with upper, lower, digit and symbol. The user changes it at first sign-in.">
          <TextInput id="u-temp" type="password" autoComplete="new-password" value={temp} onChange={(e) => setTemp(e.target.value)} />
        </Field>
      </div>
    </Drawer>
  );
}

function BranchesAdmin() {
  const meta = useMeta();
  return (
    <Panel title="Branches" sub="Branch master (reference data seeded by Flyway V2)" flush>
      <DataTable
        rows={meta.data?.branches}
        loading={meta.isLoading}
        rowKey={(b) => b.branchCode}
        empty={<EmptyState title="No branches" />}
        columns={[
          { key: 'c', header: 'Code', render: (b) => <span className="mono">{b.branchCode}</span> },
          { key: 'n', header: 'Name', render: (b) => b.branchName },
          { key: 'city', header: 'City', render: (b) => b.city },
          { key: 's', header: 'State', render: (b) => b.state },
          { key: 'a', header: 'Status', render: (b) => <Badge tone={b.active ? 'ok' : 'bad'}>{b.active ? 'active' : 'inactive'}</Badge> },
        ]}
      />
    </Panel>
  );
}

function FaultInjectionAdmin() {
  const meta = useMeta();
  const qc = useQueryClient();
  const toast = useToast();
  const arm = useMutation({
    mutationFn: (point: string) => api.post<{ armed: string }>('/api/v1/admin/fault-injection', { point }),
    onSuccess: (r) => {
      toast(r.armed === 'NONE' ? 'Fault injection disarmed' : `Armed: the next ${r.armed.toLowerCase().replace('_', ' ')} will fail before commit`);
      void qc.invalidateQueries({ queryKey: ['meta'] });
    },
  });
  const armed = meta.data?.faultArmed;
  return (
    <div className={p.demoOnly}>
      <Panel title={<span className={ui.row}><span className={p.demoTag}>DEMO ONLY</span> Controlled transaction failure</span>} sub="One-shot switch: the next operation throws after its first insert and before commit, proving the whole transaction rolls back.">
        <div className={ui.stack}>
          <div className={ui.row}>
            <AlertTriangle size={16} color="var(--warn)" />
            <span>Currently armed: <strong className="mono">{armed ?? 'nothing'}</strong></span>
          </div>
          <div className={ui.row} style={{ flexWrap: 'wrap' }}>
            <Button variant="danger" onClick={() => arm.mutate('DISBURSEMENT')} busy={arm.isPending}>Fail next disbursement</Button>
            <Button variant="danger" onClick={() => arm.mutate('SUBMISSION')}>Fail next submission</Button>
            <Button variant="danger" onClick={() => arm.mutate('CORE_PUSH')}>Fail next core push</Button>
            <Button onClick={() => arm.mutate('NONE')} disabled={!armed}>Disarm</Button>
          </div>
          <ol style={{ margin: 0, paddingLeft: 18, fontSize: 13, lineHeight: 1.7 }}>
            <li>Arm "Fail next disbursement".</li>
            <li>As DO.KAVYA, disburse a credit-approved loan. It fails with FAULT_INJECTED.</li>
            <li>Open the application: status is still Credit Approval, there is no disbursement row and no new history row.</li>
            <li>Disburse again: it succeeds, because the switch fires only once.</li>
          </ol>
          <p className={ui.small + ' ' + ui.muted}>The same scenario runs automatically in the integration tests and in the Verification Center against an isolated schema.</p>
        </div>
      </Panel>
    </div>
  );
}

