import { useEffect, useState } from 'react';
import { useNavigate } from 'react-router-dom';
import { useQuery } from '@tanstack/react-query';
import { ChevronRight, FileText, Plus, Search, X } from 'lucide-react';
import { Button, ButtonLink, DataTable, EmptyState, Field, Money, PageHeader, Pagination, Select, StatusPill, TextInput, cx, ui } from '../components/ui';
import { DateInput } from '../components/DateInput';
import { FoirMeter, PersonCell, ProductTag } from '../components/domain';
import s from './Applications.module.css';
import { api, qs } from '../lib/api';
import { useAuth } from '../lib/auth';
import { formatDate, sumDecimals } from '../lib/format';
import { useDebounced, useDocumentTitle, useMeta, useUrlFilters } from '../lib/hooks';
import type { ApplicationListItem, Page, Status } from '../lib/types';
import { STATUS_LABEL } from '../lib/types';

const KEYS = ['q', 'product', 'status', 'branch', 'from', 'to', 'sort', 'dir', 'page'] as const;

const STATUS_CHIPS: Array<{ status: Status; color: string }> = [
  { status: 'DRAFT', color: 'var(--st-draft)' },
  { status: 'UNDER_REVIEW', color: 'var(--st-review)' },
  { status: 'APPROVED', color: 'var(--st-credit)' },
  { status: 'DISBURSED', color: 'var(--st-disbursed)' },
  { status: 'CORE_BANKING_PUSH', color: 'var(--st-push)' },
  { status: 'EXIT', color: 'var(--st-exit)' },
  { status: 'REJECTED', color: 'var(--st-rejected)' },
];

export function ApplicationsPage() {
  useDocumentTitle('Applications');
  const { hasRole } = useAuth();
  const navigate = useNavigate();
  const meta = useMeta();
  const [f, setF] = useUrlFilters(KEYS);
  const [q, setQ] = useState(f.q);
  const dq = useDebounced(q, 300);
  useEffect(() => {
    if (dq !== f.q) setF({ q: dq });
  }, [dq, f.q, setF]);
  const page = Number(f.page || 0);
  const sort = f.sort || 'createdAt';
  const dir = (f.dir || 'desc') as 'asc' | 'desc';
  const list = useQuery({
    queryKey: ['applications', f],
    queryFn: () =>
      api.get<Page<ApplicationListItem>>(
        `/api/v1/applications${qs({ q: f.q, product: f.product, status: f.status, branch: f.branch, from: f.from, to: f.to, sort, dir, page, size: 25 })}`,
      ),
    placeholderData: (prev) => prev,
  });
  // stage totals across all branches, shared with the dashboard and the nav badges
  const pipeline = useQuery({
    queryKey: ['dashboard'],
    queryFn: () => api.get<{ pipeline: Array<{ status: Status; count: number }> }>('/api/v1/dashboard'),
    staleTime: 20_000,
  });
  // stages with no applications are left out of the response, so a missing stage means zero
  const stageCount = (st: Status) => (pipeline.data ? pipeline.data.pipeline.find((x) => x.status === st)?.count ?? 0 : undefined);
  const allCount = pipeline.data?.pipeline.reduce((a, x) => a + x.count, 0);
  const onSort = (key: string) => setF({ sort: key, dir: sort === key && dir === 'desc' ? 'asc' : 'desc' });
  const rows = list.data?.items;
  const filtered = !!(f.q || f.product || f.status || f.branch || f.from || f.to);
  const branchName = (code: string) => meta.data?.branches.find((b) => b.branchCode === code)?.branchName;

  return (
    <>
      <PageHeader
        title="Applications"
        description="Every application across branches. Filters stay in the address bar, so a view can be shared."
        actions={
          hasRole('LOAN_OFFICER') && (
            <ButtonLink to="/applications/new" variant="primary" icon={<Plus />}>
              New application
            </ButtonLink>
          )
        }
      />

      <div className={s.chips} role="group" aria-label="Filter by status">
        <button type="button" className={cx(s.chip, !f.status && s.chipOn)} aria-pressed={!f.status} onClick={() => setF({ status: '' })}>
          All
          <span className={s.chipCount}>{allCount ?? '…'}</span>
        </button>
        {STATUS_CHIPS.map((c) => (
          <button key={c.status} type="button" className={cx(s.chip, f.status === c.status && s.chipOn)} aria-pressed={f.status === c.status} onClick={() => setF({ status: f.status === c.status ? '' : c.status })}>
            <span className={s.chipDot} style={{ background: c.color }} aria-hidden="true" />
            {STATUS_LABEL[c.status]}
            <span className={s.chipCount}>{stageCount(c.status) ?? '…'}</span>
          </button>
        ))}
      </div>

      <section className={s.card} aria-labelledby="apps-title">
        <header className={s.cardHead}>
          <h2 id="apps-title" className={s.cardTitle}>
            <span className={s.cardIcon} aria-hidden="true">
              <FileText />
            </span>
            {f.status ? STATUS_LABEL[f.status as Status] ?? 'Applications' : 'All applications'}
          </h2>
          {list.data && (
            <span className={s.resultCount} aria-live="polite">
              {list.data.total} result{list.data.total === 1 ? '' : 's'}
            </span>
          )}
        </header>
        <div className={ui.filterBar}>
          <Field label="Search" htmlFor="a-q">
            <span className={s.search}>
              <Search aria-hidden="true" />
              <TextInput id="a-q" value={q} onChange={(e) => setQ(e.target.value)} placeholder="Number, customer, mobile" />
            </span>
          </Field>
          <Field label="Product" htmlFor="a-p">
            <Select id="a-p" value={f.product} onChange={(e) => setF({ product: e.target.value })}>
              <option value="">All products</option>
              <option value="PERSONAL">Personal</option>
              <option value="EDUCATION">Education</option>
            </Select>
          </Field>
          <Field label="Branch" htmlFor="a-b">
            <Select id="a-b" value={f.branch} onChange={(e) => setF({ branch: e.target.value })}>
              <option value="">All branches</option>
              {meta.data?.branches.map((b) => (
                <option key={b.branchCode} value={b.branchCode}>
                  {b.branchName}
                </option>
              ))}
            </Select>
          </Field>
          <Field label="Created from" htmlFor="a-from">
            <DateInput id="a-from" value={f.from} onChange={(v) => setF({ from: v })} />
          </Field>
          <Field label="Created to" htmlFor="a-to">
            <DateInput id="a-to" value={f.to} onChange={(v) => setF({ to: v })} />
          </Field>
          {filtered && (
            <Button
              variant="ghost"
              icon={<X />}
              className={s.clear}
              onClick={() => {
                setQ('');
                setF({ q: '', product: '', status: '', branch: '', from: '', to: '' });
              }}
            >
              Clear filters
            </Button>
          )}
        </div>
        <DataTable
          caption="Applications"
          rows={rows}
          loading={list.isLoading}
          error={list.error}
          onRetry={() => void list.refetch()}
          rowKey={(a) => a.id}
          onRowClick={(a) => navigate(`/applications/${a.id}`)}
          sort={{ key: sort, dir }}
          onSort={onSort}
          empty={<EmptyState title="No applications match these filters">Clear a filter or widen the date range.</EmptyState>}
          columns={[
            { key: 'n', header: 'Application', sortKey: 'applicationNumber', render: (a) => <span className={s.appNo}>{a.applicationNumber}</span>, footer: <span className={s.total}>Page total</span> },
            { key: 'c', header: 'Customer', sortKey: 'customer', render: (a) => <PersonCell name={a.customerName} sub={a.customerCode} seed={a.customerId} /> },
            {
              key: 'p',
              header: 'Product',
              sortKey: 'product',
              render: (a) => <ProductTag product={a.product} />,
            },
            {
              key: 'b',
              header: 'Branch',
              render: (a) => (
                <span className={s.branch}>
                  {branchName(a.branchCode) ?? a.branchCode}
                  <span className={s.branchCode}>{a.branchCode}</span>
                </span>
              ),
            },
            { key: 'amt', header: 'Amount', align: 'right', sortKey: 'amount', render: (a) => <Money value={a.requestedAmount} />, footer: rows ? <Money value={sumDecimals(rows.map((r) => r.requestedAmount))} strong /> : undefined },
            { key: 'emi', header: 'EMI', align: 'right', render: (a) => <Money value={a.proposedEmi} /> },
            { key: 'f', header: 'FOIR', render: (a) => <FoirMeter foir={a.foirPercentage} limit={meta.data?.products[a.product]?.maxFoirPercent} /> },
            { key: 's', header: 'Status', sortKey: 'status', render: (a) => <StatusPill status={a.status} /> },
            { key: 'sub', header: 'Submitted', sortKey: 'submittedAt', render: (a) => (a.submittedAt ? <span className={s.date}>{formatDate(a.submittedAt)}</span> : <span className={s.muted}>Not submitted</span>) },
            { key: 'go', header: <span className="visually-hidden">Open</span>, width: 32, render: () => <ChevronRight className={s.chev} aria-hidden="true" /> },
          ]}
        />
        {list.data && <Pagination page={page} size={25} total={list.data.total} totalPages={list.data.totalPages} onPage={(pg) => setF({ page: pg }, false)} />}
      </section>
    </>
  );
}
