import { useEffect, useMemo, useState } from 'react';
import { useNavigate, useSearchParams } from 'react-router-dom';
import { useMutation, useQuery } from '@tanstack/react-query';
import { Minus, Plus, Search, UserPlus } from 'lucide-react';
import p from './pages.module.css';
import { CustomerForm } from './Customers';
import { AmountInput, Button, Callout, Checkbox, DataTable, EmptyState, Field, KeyValue, Modal, Money, PageHeader, Panel, Select, Skeleton, TextInput, cx, ui, useToast } from '../components/ui';
import { FoirGauge, Metric, RuleChecklist } from '../components/domain';
import { api, ApiError, qs } from '../lib/api';
import { formatIndian, percent, rupees } from '../lib/format';
import { useDebounced, useDocumentTitle, useMeta } from '../lib/hooks';
import type { ApplicationDetail, CustomerDetail, CustomerListItem, EligibilityResult, Page, Product, ProductRules } from '../lib/types';

export type LoanValues = {
  branchCode: string;
  requestedAmount: string;
  tenureMonths: string;
  monthlyIncome: string;
  existingMonthlyObligations: string;
  hasCoBorrower: boolean;
  coBorrowerName: string;
  coBorrowerRelation: string;
};

const RELATIONS = ['SPOUSE', 'FATHER', 'MOTHER', 'SIBLING', 'SON', 'DAUGHTER', 'GUARDIAN', 'OTHER'];
const MONEY = /^\d{1,13}(\.\d{1,2})?$/;

/** Client-side validation (first of three layers; the API and the service validate again). */
export function validateLoan(v: LoanValues): Record<string, string> {
  const e: Record<string, string> = {};
  if (!v.branchCode) e.branchCode = 'Choose a branch';
  if (!MONEY.test(v.requestedAmount) || /^0+(\.0+)?$/.test(v.requestedAmount)) e.requestedAmount = 'Enter the amount (up to 2 decimals)';
  if (!/^\d{1,3}$/.test(v.tenureMonths) || Number(v.tenureMonths) < 1 || Number(v.tenureMonths) > 600) e.tenureMonths = 'Whole number of months, 1 to 600';
  if (!MONEY.test(v.monthlyIncome) || /^0+(\.0+)?$/.test(v.monthlyIncome)) e.monthlyIncome = 'Monthly net income must be above zero';
  if (v.existingMonthlyObligations && !MONEY.test(v.existingMonthlyObligations)) e.existingMonthlyObligations = 'Enter 0 or a positive amount';
  if (v.hasCoBorrower) {
    if (v.coBorrowerName.trim().length < 2) e.coBorrowerName = "Enter the co-borrower's name";
    if (!v.coBorrowerRelation) e.coBorrowerRelation = 'Choose the relation';
  }
  return e;
}

export function toRequest(customerId: number, product: Product, v: LoanValues, version?: number) {
  return {
    customerId,
    product,
    branchCode: v.branchCode,
    requestedAmount: v.requestedAmount,
    tenureMonths: Number(v.tenureMonths),
    monthlyIncome: v.monthlyIncome,
    existingMonthlyObligations: v.existingMonthlyObligations || '0',
    coBorrowerName: v.hasCoBorrower ? v.coBorrowerName.trim() : null,
    coBorrowerRelation: v.hasCoBorrower ? v.coBorrowerRelation : null,
    version,
  };
}

/** Loan & financials inputs: amount slider + Indian-formatted box, tenure stepper, income, obligations, co-borrower. */
export function LoanFields({ rules, values, onChange, errors, branches }: { rules?: ProductRules; values: LoanValues; onChange: (v: LoanValues) => void; errors: Record<string, string>; branches: Array<{ branchCode: string; branchName: string }> }) {
  const set = (patch: Partial<LoanValues>) => onChange({ ...values, ...patch });
  const minA = rules ? Number(rules.minAmount) : 0;
  const maxA = rules ? Number(rules.maxAmount) : 0;
  const step = 5000;
  const sliderValue = Math.min(Math.max(Number(values.requestedAmount || minA), minA), maxA || 100);
  const sliderPct = maxA > minA ? ((sliderValue - minA) / (maxA - minA)) * 100 : 0;
  const tenure = Number(values.tenureMonths || 0);
  return (
    <div className={ui.grid2}>
      <Field label="Branch" htmlFor="l-branch" error={errors.branchCode}>
        <Select id="l-branch" value={values.branchCode} invalid={!!errors.branchCode} onChange={(e) => set({ branchCode: e.target.value })}>
          <option value="">Choose a branch</option>
          {branches.map((b) => (
            <option key={b.branchCode} value={b.branchCode}>
              {b.branchCode} {'·'} {b.branchName}
            </option>
          ))}
        </Select>
      </Field>
      <div />
      <Field label="Requested amount" htmlFor="l-amt" error={errors.requestedAmount} hint={rules ? `${rupees(rules.minAmount)} to ${rupees(rules.maxAmount)} for ${rules.product}` : undefined} className={ui.span2}>
        <div style={{ display: 'grid', gridTemplateColumns: 'minmax(0,1fr) 200px', gap: 12, alignItems: 'center' }}>
          <input
            type="range"
            className={p.slider}
            aria-label="Requested amount slider"
            min={minA}
            max={maxA || 100}
            step={step}
            disabled={!rules}
            value={sliderValue}
            style={{ ['--pct' as string]: `${sliderPct}%` }}
            onChange={(e) => set({ requestedAmount: e.target.value })}
          />
          <AmountInput id="l-amt" value={values.requestedAmount} invalid={!!errors.requestedAmount} onChange={(raw) => set({ requestedAmount: raw })} />
        </div>
      </Field>
      <Field label="Tenure (months)" htmlFor="l-ten" error={errors.tenureMonths} hint={rules ? `${rules.minTenureMonths} to ${rules.maxTenureMonths} months` : undefined}>
        <div className={p.stepper}>
          <Button size="sm" icon={<Minus />} aria-label="Decrease tenure by 6 months" onClick={() => set({ tenureMonths: String(Math.max(1, tenure - 6)) })} />
          <TextInput id="l-ten" inputMode="numeric" value={values.tenureMonths} invalid={!!errors.tenureMonths} onChange={(e) => set({ tenureMonths: e.target.value.replace(/[^\d]/g, '').slice(0, 3) })} style={{ width: 90 }} />
          <Button size="sm" icon={<Plus />} aria-label="Increase tenure by 6 months" onClick={() => set({ tenureMonths: String(Math.min(600, tenure + 6)) })} />
          <span className={ui.muted} style={{ fontSize: 12 }}>
            {tenure >= 12 ? `${Math.floor(tenure / 12)} yr${tenure % 12 ? ` ${tenure % 12} mo` : ''}` : ''}
          </span>
        </div>
      </Field>
      <div />
      <Field label="Monthly net income" htmlFor="l-inc" error={errors.monthlyIncome} hint={rules ? `Minimum ${rupees(rules.minMonthlyIncome)}` : undefined}>
        <AmountInput id="l-inc" value={values.monthlyIncome} invalid={!!errors.monthlyIncome} onChange={(raw) => set({ monthlyIncome: raw })} />
      </Field>
      <Field label="Existing monthly obligations" htmlFor="l-obl" error={errors.existingMonthlyObligations} hint="Current EMIs and fixed obligations">
        <AmountInput id="l-obl" value={values.existingMonthlyObligations} invalid={!!errors.existingMonthlyObligations} onChange={(raw) => set({ existingMonthlyObligations: raw })} />
      </Field>
      <div className={ui.span2}>
        <Checkbox id="l-cob" label={`Add a co-borrower${rules && !rules.coBorrowerAllowed ? ` (not allowed for ${rules.product})` : ''}`} checked={values.hasCoBorrower} onChange={(v) => set({ hasCoBorrower: v })} />
      </div>
      {values.hasCoBorrower && (
        <>
          <Field label="Co-borrower name" htmlFor="l-cbn" error={errors.coBorrowerName}>
            <TextInput id="l-cbn" value={values.coBorrowerName} invalid={!!errors.coBorrowerName} onChange={(e) => set({ coBorrowerName: e.target.value })} />
          </Field>
          <Field label="Relation" htmlFor="l-cbr" error={errors.coBorrowerRelation}>
            <Select id="l-cbr" value={values.coBorrowerRelation} invalid={!!errors.coBorrowerRelation} onChange={(e) => set({ coBorrowerRelation: e.target.value })}>
              <option value="">Choose</option>
              {RELATIONS.map((r) => (
                <option key={r} value={r}>
                  {r.charAt(0) + r.slice(1).toLowerCase()}
                </option>
              ))}
            </Select>
          </Field>
        </>
      )}
    </div>
  );
}

/** Live EMI / FOIR / rule checklist from POST /calculator/preview (nothing is saved). */
export function CalculatorPanel({ product, values, customerId, rules }: { product?: Product; values: LoanValues; customerId?: number; rules?: ProductRules }) {
  const ready = !!product && MONEY.test(values.requestedAmount) && /^\d{1,3}$/.test(values.tenureMonths) && Number(values.tenureMonths) > 0 && MONEY.test(values.monthlyIncome) && Number(values.monthlyIncome) > 0;
  const body = useDebounced(
    ready
      ? { product, requestedAmount: values.requestedAmount, tenureMonths: Number(values.tenureMonths), monthlyIncome: values.monthlyIncome, existingMonthlyObligations: values.existingMonthlyObligations || '0', hasCoBorrower: values.hasCoBorrower, customerId }
      : null,
    350,
  );
  const preview = useQuery({
    queryKey: ['preview', body],
    queryFn: () => api.post<EligibilityResult>('/api/v1/calculator/preview', body),
    enabled: !!body,
    placeholderData: (prev) => prev,
  });
  const r = preview.data;
  return (
    <Panel title="Live assessment" sub={rules ? `${rules.product} at ${formatIndian(rules.annualInterestRate, 2)}% p.a. · rules v${rules.versionNo}` : 'Choose a product'}>
      {!body ? (
        <EmptyState title="Enter amount, tenure and income">EMI, FOIR and every lending rule update here as you type. Nothing is saved.</EmptyState>
      ) : preview.error ? (
        <Callout tone="bad">{(preview.error as Error).message}</Callout>
      ) : !r ? (
        <Skeleton height={160} />
      ) : (
        <div className={ui.stack} aria-live="polite">
          <div className={p.metrics}>
            <Metric label="Monthly EMI">{rupees(r.emi)}</Metric>
            <Metric label="FOIR">{percent(r.foirPercent)}</Metric>
          </div>
          <FoirGauge foir={r.foirPercent} limit={rules?.maxFoirPercent ?? '50'} />
          <div className={cx(ui.callout, r.eligible ? ui.calloutOk : ui.calloutBad)} style={{ fontSize: 13 }}>
            {r.eligible ? 'All rules pass. On submission this goes to UNDER REVIEW.' : `${r.checks.filter((c) => !c.passed).length} rule(s) fail. Submitting now would REJECT the application.`}
          </div>
          <RuleChecklist checks={r.checks} pendingLabels={customerId ? undefined : ['Applicant age']} />
        </div>
      )}
    </Panel>
  );
}

const EMPTY: LoanValues = { branchCode: '', requestedAmount: '', tenureMonths: '', monthlyIncome: '', existingMonthlyObligations: '0', hasCoBorrower: false, coBorrowerName: '', coBorrowerRelation: '' };

export function NewApplicationPage() {
  useDocumentTitle('New application');
  const meta = useMeta();
  const navigate = useNavigate();
  const toast = useToast();
  const [params] = useSearchParams();
  const [step, setStep] = useState(0);
  const [customer, setCustomer] = useState<{ id: number; code: string; name: string; age?: number } | null>(null);
  const [product, setProduct] = useState<Product | undefined>();
  const [values, setValues] = useState<LoanValues>(EMPTY);
  const [errors, setErrors] = useState<Record<string, string>>({});
  const [serverError, setServerError] = useState<ApiError | null>(null);
  const [confirmSubmit, setConfirmSubmit] = useState(false);
  const preselect = params.get('customer');
  const pre = useQuery({
    queryKey: ['customer', preselect],
    queryFn: () => api.get<{ customer: CustomerDetail }>(`/api/v1/customers/${preselect}`),
    enabled: !!preselect,
  });
  useEffect(() => {
    if (pre.data && !customer) {
      setCustomer({ id: pre.data.customer.id, code: pre.data.customer.customerCode, name: pre.data.customer.fullName, age: pre.data.customer.age });
      setStep(1);
    }
  }, [pre.data, customer]);

  const rules = product ? meta.data?.products[product] : undefined;

  const save = useMutation({
    mutationFn: async (submit: boolean) => {
      const app = await api.post<ApplicationDetail>('/api/v1/applications', toRequest(customer!.id, product!, values));
      if (!submit) return { app, submitted: null };
      const submitted = await api.post<{ application: ApplicationDetail; eligible: boolean }>(`/api/v1/applications/${app.id}/submit`);
      return { app, submitted };
    },
    onSuccess: ({ app, submitted }) => {
      if (!submitted) toast(`Draft ${app.applicationNumber} saved`);
      else if (submitted.eligible) toast(`${app.applicationNumber} is eligible and now Under Review`);
      else toast(`${app.applicationNumber} was rejected at submission: see the failed rules`, 'bad');
      navigate(`/applications/${app.id}`);
    },
    onError: (e) => {
      setConfirmSubmit(false);
      if (e instanceof ApiError) {
        setServerError(e);
        const f = e.fieldMap();
        if (Object.keys(f).length) {
          setErrors(f);
          setStep(2);
        }
      }
    },
  });

  const stepsDone = [!!customer, !!product, Object.keys(validateLoan(values)).length === 0];
  const next = () => {
    if (step === 2) {
      const e = validateLoan(values);
      setErrors(e);
      if (Object.keys(e).length) return;
    }
    setStep((s) => Math.min(3, s + 1));
  };
  const STEP_LABELS = ['Customer', 'Product', 'Loan and financials', 'Review and save'];

  return (
    <>
      <PageHeader eyebrow="Origination" title="New application" description="A draft can be edited until it is submitted. Submission runs every lending rule against the business date." />
      <div className={p.wizard}>
        <ol className={p.steps} aria-label="Progress">
          {STEP_LABELS.map((l, i) => (
            <li key={l} className={cx(p.wstep, i === step && p.wcurrent, i < step && stepsDone[i] && p.wdone)} aria-current={i === step ? 'step' : undefined}>
              <span className={p.wnum}>{i + 1}</span>
              <button type="button" onClick={() => i <= step && setStep(i)} style={{ border: 'none', background: 'none', padding: 0, font: 'inherit', color: 'inherit', cursor: i <= step ? 'pointer' : 'default', textAlign: 'left' }}>
                {l}
              </button>
            </li>
          ))}
        </ol>

        <div className={ui.stack}>
          {serverError && (
            <Callout tone="bad" title={serverError.code === 'ACTIVE_APPLICATION_EXISTS' ? 'An active application already exists' : 'Could not save'}>
              {serverError.message}
              {typeof serverError.details.applicationId === 'number' && (
                <div style={{ marginTop: 6 }}>
                  <a href={`/applications/${serverError.details.applicationId}`} className="mono">
                    Open {String(serverError.details.applicationNumber)}
                  </a>
                </div>
              )}
            </Callout>
          )}
          {step === 0 && <CustomerStep onPick={(c) => { setCustomer(c); setStep(1); }} />}
          {step === 1 && (
            <Panel title="Choose a product" sub="Limits shown are the current configuration; the version in force at submission is snapshotted onto the application.">
              {!meta.data ? (
                <Skeleton height={140} />
              ) : (
                <div className={p.products}>
                  {(Object.values(meta.data.products) as ProductRules[]).map((r) => (
                    <button key={r.product} type="button" className={cx(p.productCard, product === r.product && p.productOn)} aria-pressed={product === r.product} onClick={() => {
                        setProduct(r.product);
                        setValues((v) => ({ ...v, requestedAmount: String(Number(r.minAmount) * 2), tenureMonths: String(r.minTenureMonths * 2), hasCoBorrower: false }));
                        setStep(2);
                      }}>
                      <span className={p.productName}>{r.product === 'PERSONAL' ? 'Personal loan' : 'Education loan'}</span>
                      <dl className={p.productFacts}>
                        <dt>Amount</dt>
                        <dd>{rupees(r.minAmount)} to {rupees(r.maxAmount)}</dd>
                        <dt>Tenure</dt>
                        <dd>{r.minTenureMonths} to {r.maxTenureMonths} months</dd>
                        <dt>Min income</dt>
                        <dd>{rupees(r.minMonthlyIncome)} / month</dd>
                        <dt>Rate</dt>
                        <dd>{formatIndian(r.annualInterestRate, 2)}% p.a.</dd>
                        <dt>Max FOIR</dt>
                        <dd>{percent(r.maxFoirPercent)}</dd>
                        <dt>Co-borrower</dt>
                        <dd>{r.coBorrowerAllowed ? 'Allowed' : 'Not allowed'}</dd>
                        <dt>Age</dt>
                        <dd>{r.minAgeYears} to {r.maxAgeYears} years</dd>
                      </dl>
                    </button>
                  ))}
                </div>
              )}
            </Panel>
          )}
          {step === 2 && (
            <Panel title="Loan and financials" sub={customer ? `${customer.name} (${customer.code})` : undefined}>
              <LoanFields rules={rules} values={values} onChange={setValues} errors={errors} branches={meta.data?.branches.filter((b) => b.active) ?? []} />
            </Panel>
          )}
          {step === 3 && customer && product && (
            <Panel title="Review" sub="Save as a draft to continue later, or submit now for the eligibility assessment.">
              <KeyValue
                items={[
                  ['Customer', `${customer.name} (${customer.code})`],
                  ['Product', product],
                  ['Branch', values.branchCode],
                  ['Requested amount', <Money key="a" value={values.requestedAmount} />],
                  ['Tenure', `${values.tenureMonths} months`],
                  ['Monthly net income', <Money key="i" value={values.monthlyIncome} />],
                  ['Existing obligations', <Money key="o" value={values.existingMonthlyObligations || '0'} />],
                  ['Co-borrower', values.hasCoBorrower ? `${values.coBorrowerName} (${values.coBorrowerRelation.toLowerCase()})` : 'None'],
                ]}
              />
            </Panel>
          )}
          <div className={cx(ui.row, ui.between)}>
            <Button onClick={() => setStep((s) => Math.max(0, s - 1))} disabled={step === 0}>
              Back
            </Button>
            {step < 3 ? (
              <Button variant="dark" onClick={next} disabled={(step === 0 && !customer) || (step === 1 && !product)}>
                Continue
              </Button>
            ) : (
              <div className={ui.row}>
                <Button onClick={() => save.mutate(false)} busy={save.isPending && !confirmSubmit}>
                  Save draft
                </Button>
                <Button variant="primary" onClick={() => setConfirmSubmit(true)}>
                  Save and submit
                </Button>
              </div>
            )}
          </div>
        </div>

        <div className={p.side}>
          {customer && (
            <div className={p.customerPick} style={{ marginBottom: 12 }}>
              <div>
                <div style={{ fontWeight: 600 }}>{customer.name}</div>
                <div className="mono" style={{ fontSize: 12, color: 'var(--muted)' }}>
                  {customer.code}
                  {customer.age !== undefined && ` · age ${customer.age}`}
                </div>
              </div>
              <Button size="sm" variant="ghost" onClick={() => { setCustomer(null); setStep(0); }} style={{ marginLeft: 'auto' }}>
                Change
              </Button>
            </div>
          )}
          <CalculatorPanel product={product} values={values} customerId={customer?.id} rules={rules} />
        </div>
      </div>
      {confirmSubmit && (
        <Modal
          title="Submit for assessment?"
          onClose={() => setConfirmSubmit(false)}
          footer={
            <>
              <Button onClick={() => setConfirmSubmit(false)}>Cancel</Button>
              <Button variant="primary" onClick={() => save.mutate(true)} busy={save.isPending} data-autofocus>
                Submit application
              </Button>
            </>
          }
        >
          <p>The current product rules are snapshotted and every rule is evaluated. Eligible applications move to Under Review; ineligible ones are rejected with all failed rules listed. A submitted application can no longer be edited.</p>
        </Modal>
      )}
    </>
  );
}

function CustomerStep({ onPick }: { onPick: (c: { id: number; code: string; name: string; age?: number }) => void }) {
  const [q, setQ] = useState('');
  const dq = useDebounced(q, 250);
  const [creating, setCreating] = useState(false);
  const list = useQuery({
    queryKey: ['customers', dq, 0],
    queryFn: () => api.get<Page<CustomerListItem>>(`/api/v1/customers${qs({ q: dq, size: 8 })}`),
    placeholderData: (prev) => prev,
  });
  const rows = useMemo(() => list.data?.items ?? [], [list.data]);
  return (
    <Panel title="Pick or create a customer" actions={<Button size="sm" icon={<UserPlus />} onClick={() => setCreating(true)}>New customer</Button>} flush>
      <div className={ui.filterBar}>
        <Field label="Search customers" htmlFor="pick-q">
          <div className={ui.affix}>
            <span className={ui.prefix} aria-hidden="true">
              <Search size={14} />
            </span>
            <TextInput id="pick-q" autoFocus value={q} onChange={(e) => setQ(e.target.value)} placeholder="Customer ID, name or mobile" style={{ width: 340 }} />
          </div>
        </Field>
      </div>
      <DataTable
        rows={rows}
        loading={list.isLoading}
        error={list.error}
        rowKey={(c) => c.id}
        skeletonRows={5}
        onRowClick={(c) => onPick({ id: c.id, code: c.customerCode, name: c.fullName, age: c.age })}
        empty={<EmptyState title="No matching customer" action={<Button size="sm" onClick={() => setCreating(true)}>Create a new customer</Button>} />}
        columns={[
          { key: 'c', header: 'Customer ID', render: (c) => <span className="mono">{c.customerCode}</span> },
          { key: 'n', header: 'Name', render: (c) => c.fullName },
          { key: 'm', header: 'Mobile', render: (c) => <span className="mono">{c.mobileMasked}</span> },
          { key: 'a', header: 'Age', align: 'right', render: (c) => <span className="mono">{c.age}</span> },
          { key: 'act', header: 'Active apps', align: 'right', render: (c) => <span className="mono">{c.activeApplications}</span> },
        ]}
      />
      {creating && <CustomerForm onClose={() => setCreating(false)} onSaved={(c) => onPick({ id: c.id, code: c.customerCode, name: c.fullName, age: c.age })} />}
    </Panel>
  );
}
