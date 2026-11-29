import { useEffect, useState } from 'react';
import { Link, useNavigate, useParams } from 'react-router-dom';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { Controller, useForm } from 'react-hook-form';
import { zodResolver } from '@hookform/resolvers/zod';
import { z } from 'zod';
import { Eye, Pencil, Plus, Search } from 'lucide-react';
import {
  Badge,
  Button,
  ButtonLink,
  Callout,
  CopyButton,
  DataTable,
  Drawer,
  EmptyState,
  ErrorState,
  Field,
  KeyValue,
  Modal,
  Money,
  PageHeader,
  Pagination,
  Panel,
  Skeleton,
  StatusPill,
  TextInput,
  ui,
  useToast,
} from '../components/ui';
import { DateInput } from '../components/DateInput';
import { PersonCell, ProductTag } from '../components/domain';
import { api, ApiError, qs } from '../lib/api';
import { useAuth } from '../lib/auth';
import { formatDate, formatDateTime } from '../lib/format';
import { useDebounced, useDocumentTitle, useMeta, useUrlFilters } from '../lib/hooks';
import type { ApplicationListItem, CustomerDetail, CustomerListItem, Page } from '../lib/types';

export function CustomersPage() {
  useDocumentTitle('Customers');
  const { hasRole } = useAuth();
  const navigate = useNavigate();
  const [f, setF] = useUrlFilters(['q', 'page'] as const);
  const [q, setQ] = useState(f.q);
  const dq = useDebounced(q, 300);
  const page = Number(f.page || 0);
  const [creating, setCreating] = useState(false);
  useEffect(() => {
    if (dq !== f.q) setF({ q: dq });
  }, [dq, f.q, setF]);
  const list = useQuery({
    queryKey: ['customers', f.q, page],
    queryFn: () => api.get<Page<CustomerListItem>>(`/api/v1/customers${qs({ q: f.q, page, size: 20 })}`),
    placeholderData: (prev) => prev,
  });
  return (
    <>
      <PageHeader
        eyebrow="Origination"
        title="Customers"
        description="Search by customer ID, part of the name, or mobile. Identifiers are masked in lists."
        actions={hasRole('LOAN_OFFICER') && <Button variant="primary" icon={<Plus />} onClick={() => setCreating(true)}>New customer</Button>}
      />
      <Panel flush>
        <div className={ui.filterBar}>
          <Field label="Search" htmlFor="cust-q" className={ui.span2}>
            <div className={ui.affix}>
              <span className={ui.prefix} aria-hidden="true">
                <Search size={14} />
              </span>
              <TextInput id="cust-q" value={q} onChange={(e) => setQ(e.target.value)} placeholder="C-000012, Sharma, 98765" style={{ width: 320 }} />
            </div>
          </Field>
        </div>
        <DataTable
          caption="Customers"
          rows={list.data?.items}
          loading={list.isLoading}
          error={list.error}
          onRetry={() => void list.refetch()}
          rowKey={(c) => c.id}
          onRowClick={(c) => navigate(`/customers/${c.id}`)}
          empty={
            <EmptyState title={f.q ? `No customer matches “${f.q}”` : 'No customers yet'} action={hasRole('LOAN_OFFICER') && <Button size="sm" onClick={() => setCreating(true)}>Create a customer</Button>}>
              {f.q ? 'Try the customer ID (C-000001), a few letters of the name, or the first digits of the mobile.' : 'Customers created by loan officers appear here.'}
            </EmptyState>
          }
          columns={[
            { key: 'name', header: 'Customer', render: (c) => <PersonCell name={c.fullName} sub={c.customerCode} seed={c.id} /> },
            { key: 'mobile', header: 'Mobile', render: (c) => <span className="mono">{c.mobileMasked}</span> },
            { key: 'age', header: 'Age', align: 'right', render: (c) => <span className={ui.strong}>{c.age}</span> },
            { key: 'city', header: 'City', render: (c) => c.city },
            { key: 'kyc', header: 'KYC', render: (c) => <Badge tone={c.kycStatus === 'VERIFIED' ? 'ok' : 'warn'}>{c.kycStatus.charAt(0) + c.kycStatus.slice(1).toLowerCase()}</Badge> },
            { key: 'active', header: 'Active apps', align: 'right', render: (c) => <span className={ui.strong}>{c.activeApplications}</span> },
            { key: 'disb', header: 'Disbursed', align: 'right', render: (c) => <Money value={c.disbursedTotal} /> },
          ]}
        />
        {list.data && <Pagination page={page} size={20} total={list.data.total} totalPages={list.data.totalPages} onPage={(pg) => setF({ page: pg }, false)} />}
      </Panel>
      {creating && <CustomerForm onClose={() => setCreating(false)} onSaved={(c) => navigate(`/customers/${c.id}`)} />}
    </>
  );
}

const customerSchema = (editing: boolean) =>
  z.object({
    fullName: z.string().trim().min(2, 'Enter the full name').max(120).regex(/^[\p{L}][\p{L} .'-]+$/u, 'Letters, spaces, dot, apostrophe and hyphen only'),
    dateOfBirth: z.string().regex(/^\d{4}-\d{2}-\d{2}$/, 'Pick the date of birth'),
    mobile: z.string().trim().regex(/^[6-9]\d{9}$/, 'Exactly 10 digits, starting with 6-9'),
    email: z.union([z.literal(''), z.string().trim().email('Enter a valid email or leave it empty')]),
    addressLine1: z.string().trim().min(3, 'Address line 1 is required').max(150),
    addressLine2: z.string().trim().max(150),
    city: z.string().trim().min(2, 'City is required').max(60),
    state: z.string().trim().min(2, 'State is required').max(60),
    pinCode: z.string().trim().regex(/^[1-9]\d{5}$/, '6 digits, cannot start with 0'),
    pan: editing ? z.union([z.literal(''), z.string().trim().toUpperCase().regex(/^[A-Z]{5}\d{4}[A-Z]$/, 'Format ABCDE1234F')]) : z.string().trim().toUpperCase().regex(/^[A-Z]{5}\d{4}[A-Z]$/, 'Format ABCDE1234F'),
    aadhaar: editing
      ? z.union([z.literal(''), z.string().transform((v) => v.replace(/[\s-]/g, '')).pipe(z.string().regex(/^[2-9]\d{11}$/, '12 digits, cannot start with 0 or 1'))])
      : z.string().transform((v) => v.replace(/[\s-]/g, '')).pipe(z.string().regex(/^[2-9]\d{11}$/, '12 digits, cannot start with 0 or 1')),
  });
type CustomerForm = z.infer<ReturnType<typeof customerSchema>>;

type DuplicateDetails = { customerId?: number; customerCode?: string; customerName?: string; activeApplications?: Array<{ applicationId: number; applicationNumber: string; product: string; status: string }> };

export function CustomerForm({ existing, onClose, onSaved }: { existing?: CustomerDetail; onClose: () => void; onSaved: (c: CustomerDetail) => void }) {
  const editing = !!existing;
  const qc = useQueryClient();
  const toast = useToast();
  const meta = useMeta();
  const [dup, setDup] = useState<{ message: string; details: DuplicateDetails } | null>(null);
  const [formError, setFormError] = useState<string | null>(null);
  const { register, control, handleSubmit, formState, setError } = useForm<CustomerForm>({
    resolver: zodResolver(customerSchema(editing)),
    defaultValues: existing
      ? { fullName: existing.fullName, dateOfBirth: existing.dateOfBirth, mobile: existing.mobile ?? '', email: existing.email ?? '', addressLine1: existing.addressLine1, addressLine2: existing.addressLine2 ?? '', city: existing.city, state: existing.state, pinCode: existing.pinCode, pan: '', aadhaar: '' }
      : { email: '', addressLine2: '' },
  });
  const save = useMutation({
    mutationFn: (v: CustomerForm) => {
      const body = { ...v, email: v.email || null, addressLine2: v.addressLine2 || null, pan: v.pan || null, aadhaar: v.aadhaar || null, version: existing?.version };
      return existing ? api.put<CustomerDetail>(`/api/v1/customers/${existing.id}`, body) : api.post<CustomerDetail>('/api/v1/customers', body);
    },
    onSuccess: (c) => {
      void qc.invalidateQueries({ queryKey: ['customers'] });
      void qc.invalidateQueries({ queryKey: ['customer', String(c.id)] });
      toast(editing ? `Saved ${c.customerCode}` : `Created customer ${c.customerCode}`);
      onSaved(c);
      onClose();
    },
    onError: (e) => {
      if (!(e instanceof ApiError)) return setFormError('Could not save');
      if (e.code === 'DUPLICATE_MOBILE' || e.code === 'DUPLICATE_PAN' || e.code === 'DUPLICATE_AADHAAR') {
        setDup({ message: e.message, details: e.details as DuplicateDetails });
        return;
      }
      const f = e.fieldMap();
      Object.entries(f).forEach(([k, m]) => setError(k as keyof CustomerForm, { message: m }));
      if (!Object.keys(f).length) setFormError(e.message);
    },
  });
  const err = formState.errors;
  const maxDob = meta.data?.businessDate.businessDate;
  return (
    <Drawer
      title={editing ? `Edit ${existing.customerCode}` : 'New customer'}
      onClose={onClose}
      footer={
        <>
          <Button onClick={onClose}>Cancel</Button>
          <Button variant="primary" type="submit" form="customer-form" busy={save.isPending}>
            {editing ? 'Save changes' : 'Create customer'}
          </Button>
        </>
      }
    >
      <form id="customer-form" noValidate onSubmit={handleSubmit((v) => save.mutate(v))} className={ui.stack}>
        {dup && (
          <Callout tone="bad" title="This customer already exists">
            <p style={{ marginBottom: 8 }}>{dup.message}</p>
            <div className={ui.row} style={{ flexWrap: 'wrap' }}>
              {dup.details.customerId && (
                <Link to={`/customers/${dup.details.customerId}`} onClick={onClose}>
                  Open {dup.details.customerCode} ({dup.details.customerName})
                </Link>
              )}
              {dup.details.activeApplications?.map((a) => (
                <Link key={a.applicationId} to={`/applications/${a.applicationId}`} onClick={onClose} className="mono">
                  {a.applicationNumber} {'·'} {a.status}
                </Link>
              ))}
            </div>
          </Callout>
        )}
        {formError && <Callout tone="bad">{formError}</Callout>}
        <div className={ui.grid2}>
          <Field label="Full name" htmlFor="c-name" error={err.fullName?.message} className={ui.span2}>
            <TextInput id="c-name" invalid={!!err.fullName} {...register('fullName')} />
          </Field>
          <Field label="Date of birth" htmlFor="c-dob" error={err.dateOfBirth?.message} hint="Age is checked against the business date at submission">
            <Controller
              name="dateOfBirth"
              control={control}
              render={({ field }) => <DateInput id="c-dob" max={maxDob} invalid={!!err.dateOfBirth} value={field.value ?? ''} onChange={field.onChange} onBlur={field.onBlur} inputRef={field.ref} />}
            />
          </Field>
          <Field label="Mobile" htmlFor="c-mob" error={err.mobile?.message}>
            <TextInput id="c-mob" inputMode="numeric" maxLength={10} className="mono" invalid={!!err.mobile} {...register('mobile')} />
          </Field>
          <Field label="Email (optional)" htmlFor="c-email" error={err.email?.message} className={ui.span2}>
            <TextInput id="c-email" type="email" invalid={!!err.email} {...register('email')} />
          </Field>
          <Field label="Address line 1" htmlFor="c-a1" error={err.addressLine1?.message} className={ui.span2}>
            <TextInput id="c-a1" invalid={!!err.addressLine1} {...register('addressLine1')} />
          </Field>
          <Field label="Address line 2 (optional)" htmlFor="c-a2" error={err.addressLine2?.message} className={ui.span2}>
            <TextInput id="c-a2" {...register('addressLine2')} />
          </Field>
          <Field label="City" htmlFor="c-city" error={err.city?.message}>
            <TextInput id="c-city" invalid={!!err.city} {...register('city')} />
          </Field>
          <Field label="State" htmlFor="c-state" error={err.state?.message}>
            <TextInput id="c-state" invalid={!!err.state} {...register('state')} />
          </Field>
          <Field label="PIN code" htmlFor="c-pin" error={err.pinCode?.message}>
            <TextInput id="c-pin" inputMode="numeric" maxLength={6} className="mono" invalid={!!err.pinCode} {...register('pinCode')} />
          </Field>
          <div />
          <Field label="PAN" htmlFor="c-pan" error={err.pan?.message} hint={editing ? `On file: ${existing.panMasked}. Leave blank to keep.` : 'ABCDE1234F'}>
            <TextInput id="c-pan" className="mono" maxLength={10} autoCapitalize="characters" invalid={!!err.pan} {...register('pan')} />
          </Field>
          <Field label="Aadhaar" htmlFor="c-aad" error={err.aadhaar?.message} hint={editing ? `On file: ${existing.aadhaarMasked}. Leave blank to keep.` : 'Encrypted at rest; only the last 4 digits are shown'}>
            <TextInput id="c-aad" className="mono" inputMode="numeric" maxLength={14} autoComplete="off" invalid={!!err.aadhaar} {...register('aadhaar')} />
          </Field>
        </div>
      </form>
    </Drawer>
  );
}

export function CustomerDetailPage() {
  const { id } = useParams();
  const { hasRole } = useAuth();
  const toast = useToast();
  const navigate = useNavigate();
  const [editing, setEditing] = useState(false);
  const [kyc, setKyc] = useState<{ pan: string; aadhaar: string | null } | null>(null);
  const q = useQuery({
    queryKey: ['customer', id],
    queryFn: () => api.get<{ customer: CustomerDetail; applications: ApplicationListItem[]; disbursedTotal: string; activeApplications: number }>(`/api/v1/customers/${id}`),
  });
  const reveal = useMutation({
    mutationFn: () => api.post<{ pan: string; aadhaar: string | null }>(`/api/v1/customers/${id}/kyc-reveal`),
    onSuccess: setKyc,
    onError: (e) => toast(e instanceof Error ? e.message : 'Could not reveal', 'bad'),
  });
  useDocumentTitle(q.data?.customer.fullName ?? 'Customer');
  if (q.error) return <ErrorState error={q.error} onRetry={() => void q.refetch()} />;
  const c = q.data?.customer;
  return (
    <>
      <PageHeader
        eyebrow={c ? c.customerCode : 'Customer'}
        title={c?.fullName ?? ' '}
        description={c ? `Customer since ${formatDate(c.createdAt)} · created by ${c.createdBy}` : undefined}
        actions={
          c && (
            <>
              {hasRole('LOAN_OFFICER') && (
                <Button icon={<Pencil />} onClick={() => setEditing(true)}>
                  Edit
                </Button>
              )}
              {hasRole('LOAN_OFFICER') && (
                <ButtonLink to={`/applications/new?customer=${c.id}`} variant="primary" icon={<Plus />}>New application</ButtonLink>
              )}
            </>
          )
        }
      />
      <div style={{ display: 'grid', gridTemplateColumns: 'minmax(0,1fr) minmax(0,1fr)', gap: 16, alignItems: 'start' }}>
        <Panel title="Profile" flush>
          {c ? (
            <KeyValue
              items={[
                ['Customer ID', <span className="mono" key="id">{c.customerCode} <CopyButton text={c.customerCode} label="customer ID" /></span>],
                ['Date of birth', `${formatDate(c.dateOfBirth)} (age ${c.age})`],
                ['Mobile', <span className="mono" key="m">{c.mobile ?? c.mobileMasked}</span>],
                ['Email', c.email ?? c.emailMasked ?? '—'],
                ['Address', [c.addressLine1, c.addressLine2].filter(Boolean).join(', ')],
                ['City / State / PIN', `${c.city}, ${c.state} ${c.pinCode}`],
                ['Last updated', c.updatedAt ? formatDateTime(c.updatedAt) : 'Never'],
                ['Record version', <span className="mono" key="v">{c.version}</span>],
              ]}
            />
          ) : (
            <div style={{ padding: 16 }}>
              <Skeleton height={160} />
            </div>
          )}
        </Panel>
        <Panel
          title="KYC"
          sub="PAN and Aadhaar are masked. Revealing them is restricted and audited."
          actions={
            hasRole('CREDIT_OFFICER', 'AUDITOR') && !kyc && (
              <Button size="sm" icon={<Eye />} onClick={() => reveal.mutate()} busy={reveal.isPending}>
                Reveal
              </Button>
            )
          }
          flush
        >
          {c ? (
            <KeyValue
              items={[
                ['Status', <Badge key="k" tone={c.kycStatus === 'VERIFIED' ? 'ok' : 'warn'}>{c.kycStatus.toLowerCase()}</Badge>],
                ['Active applications', <span className="mono" key="a">{q.data?.activeApplications}</span>],
                ['PAN', <span className="mono" key="p">{kyc?.pan ?? c.panMasked}</span>],
                ['Aadhaar', <span className="mono" key="ad">{kyc ? kyc.aadhaar ?? 'Not on file (seeded record)' : c.aadhaarMasked}</span>],
                ['Disbursed to date', <Money key="d" value={q.data?.disbursedTotal} />],
                ['Applications', <span className="mono" key="n">{q.data?.applications.length}</span>],
              ]}
            />
          ) : (
            <div style={{ padding: 16 }}>
              <Skeleton height={120} />
            </div>
          )}
        </Panel>
      </div>
      <div style={{ height: 16 }} />
      <Panel title="Applications" flush>
        <DataTable
          rows={q.data?.applications}
          loading={q.isLoading}
          rowKey={(a) => a.id}
          onRowClick={(a) => navigate(`/applications/${a.id}`)}
          empty={<EmptyState title="No applications for this customer yet" />}
          columns={[
            { key: 'n', header: 'Application', render: (a) => <Link to={`/applications/${a.id}`} className="mono" onClick={(e) => e.stopPropagation()}>{a.applicationNumber}</Link> },
            { key: 'p', header: 'Product', render: (a) => <ProductTag product={a.product} /> },
            { key: 'amt', header: 'Amount', align: 'right', render: (a) => <Money value={a.requestedAmount} /> },
            { key: 'emi', header: 'EMI', align: 'right', render: (a) => <Money value={a.proposedEmi} /> },
            { key: 's', header: 'Status', render: (a) => <StatusPill status={a.status} /> },
            { key: 'c', header: 'Created', render: (a) => formatDate(a.createdAt) },
          ]}
        />
      </Panel>
      {editing && c && <CustomerForm existing={c} onClose={() => setEditing(false)} onSaved={() => void q.refetch()} />}
      {kyc && (
        <Modal title="KYC revealed" onClose={() => setKyc(null)} footer={<Button variant="primary" onClick={() => setKyc(null)}>Hide again</Button>}>
          <p>This view was recorded in the audit log under your user code.</p>
          <KeyValue items={[['PAN', <span className="mono" key="p">{kyc.pan}</span>], ['Aadhaar', <span className="mono" key="a">{kyc.aadhaar ?? 'Not on file'}</span>]]} />
        </Modal>
      )}
    </>
  );
}
