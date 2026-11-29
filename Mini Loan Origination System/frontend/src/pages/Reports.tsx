import { useMemo, useState, type ReactNode } from 'react';
import { Link, useParams } from 'react-router-dom';
import { useQuery } from '@tanstack/react-query';
import { Bar, BarChart, CartesianGrid, Legend, Line, LineChart, ResponsiveContainer, Tooltip, XAxis, YAxis } from 'recharts';
import { AlarmClock, Building2, Code2, FileSpreadsheet, FileText, Landmark, PieChart, Printer, Repeat, Sheet, TrendingUp, UserX } from 'lucide-react';
import p from './pages.module.css';
import r from './Reports.module.css';
import { AnchorButton, Button, DataTable, Drawer, EmptyState, ErrorState, Field, Money, PageHeader, Pagination, Select, StatusPill, cx, ui, type Column } from '../components/ui';
import { PersonCell, ProductTag } from '../components/domain';
import { DateInput } from '../components/DateInput';
import { api, qs } from '../lib/api';
import { formatDate, formatDateTime, formatIndian, rupeesCompact } from '../lib/format';
import { useDocumentTitle, useMeta, useUrlFilters } from '../lib/hooks';
import type { Status } from '../lib/types';
import { STATUS_LABEL } from '../lib/types';

interface ReportInfo {
  code: string;
  title: string;
  parameters: string[];
  sortKeys: string[];
}
interface ReportOutput {
  info: ReportInfo;
  sql: string;
  parameters: Array<{ position: number; name: string; value: string }>;
  columns: Array<{ name: string; type: string }>;
  rows: Array<Record<string, string | number | null>>;
  totalRows: number;
  totals: Record<string, string>;
  page: number;
  size: number;
}
type Row = Record<string, string | number | null>;

const REPORTS: Record<string, { short: string; title: string; desc: string; group: string; icon: ReactNode }> = {
  R1_APPLICATION_REGISTER: { short: 'R1', title: 'Application register', desc: 'Every application with amount, EMI and status', group: 'Registers', icon: <FileText /> },
  R2A_PRODUCT_PIPELINE: { short: 'R2a', title: 'Product pipeline', desc: 'Count and value by product and stage', group: 'Pipeline', icon: <PieChart /> },
  R2B_BRANCH_PIPELINE: { short: 'R2b', title: 'Branch pipeline', desc: 'Count and value by branch and product', group: 'Pipeline', icon: <Building2 /> },
  R3A_DISBURSEMENT_SUMMARY: { short: 'R3a', title: 'Disbursement summary', desc: 'Amount paid out by day, month or quarter', group: 'Disbursement', icon: <TrendingUp /> },
  R3B_BRANCH_DISBURSEMENT: { short: 'R3b', title: 'Branch disbursement', desc: 'Amount paid out per branch', group: 'Disbursement', icon: <Landmark /> },
  R4_OVERDUE_REVIEWS: { short: 'R4', title: 'Overdue reviews', desc: 'Under review longer than the threshold', group: 'Follow-up', icon: <AlarmClock /> },
  R5_CUSTOMERS_WITHOUT_DISBURSEMENT: { short: 'R5', title: 'Customers without a loan', desc: 'Applied, but nothing disbursed yet', group: 'Follow-up', icon: <UserX /> },
  R6_REPEAT_APPLICANTS: { short: 'R6', title: 'Repeat applicants', desc: 'Customers with more than one application', group: 'Follow-up', icon: <Repeat /> },
};

const COL_LABEL: Record<string, string> = {
  application_number: 'Application',
  customer_code: 'Customer ID',
  customer_name: 'Customer',
  product: 'Product',
  branch_code: 'Branch',
  branch_name: 'Branch name',
  requested_amount: 'Requested',
  proposed_emi: 'EMI',
  status: 'Status',
  submitted_at: 'Submitted',
  application_count: 'Applications',
  period: 'Period',
  disbursement_count: 'Disbursements',
  total_amount: 'Amount disbursed',
  days_waiting: 'Waiting',
  mobile_masked: 'Mobile',
  last_application_at: 'Last application',
  disbursed_count: 'Disbursed',
  rejected_count: 'Rejected',
};
const STAT_LABEL: Record<string, string> = {
  requested_amount: 'Total requested',
  application_count: 'Applications',
  disbursement_count: 'Disbursements',
  total_amount: 'Amount disbursed',
  disbursed_count: 'Disbursed',
  rejected_count: 'Rejected',
};

const FILTER_KEYS = ['product', 'status', 'branch', 'from', 'to', 'granularity', 'asOf', 'sort', 'dir', 'page'] as const;
const MONTHS = ['Jan', 'Feb', 'Mar', 'Apr', 'May', 'Jun', 'Jul', 'Aug', 'Sep', 'Oct', 'Nov', 'Dec'];

const colLabel = (name: string) => COL_LABEL[name] ?? name.replaceAll('_', ' ').replace(/^./, (c) => c.toUpperCase());
// some counts arrive typed as decimal; the name is the reliable signal
const isCount = (c: { name: string; type: string }) => c.type === 'integer' || c.name.endsWith('_count');
const seedOf = (text: string) => [...text].reduce((a, ch) => a + ch.charCodeAt(0), 0);

function formatPeriod(v: string): string {
  const month = /^(\d{4})-(\d{2})$/.exec(v);
  if (month) return `${MONTHS[+month[2] - 1]} ${month[1]}`;
  if (/^\d{4}-\d{2}-\d{2}$/.test(v)) return formatDate(v);
  return v;
}

export function ReportsPage() {
  const { code = 'R1_APPLICATION_REGISTER' } = useParams();
  const meta = REPORTS[code];
  useDocumentTitle(meta ? `${meta.short} ${meta.title}` : 'Reports');
  const metaQ = useMeta();
  const [f, setF] = useUrlFilters(FILTER_KEYS);
  const [showSql, setShowSql] = useState(false);
  const list = useQuery({ queryKey: ['reports'], queryFn: () => api.get<ReportInfo[]>('/api/v1/reports') });
  const info = list.data?.find((x) => x.code === code);
  const page = Number(f.page || 0);
  const params = useMemo(() => {
    const out: Record<string, string> = {};
    info?.parameters.forEach((k) => {
      const v = (f as Record<string, string>)[k];
      if (v) out[k] = v;
    });
    return out;
  }, [info, f]);
  const query = useQuery({
    queryKey: ['report', code, params, f.sort, f.dir, page],
    queryFn: () => api.get<ReportOutput>(`/api/v1/reports/${code}${qs({ ...params, sort: f.sort, dir: f.dir, page, size: 50 })}`),
    enabled: !!info,
    placeholderData: (prev) => prev,
  });
  const out = query.data?.info.code === code ? query.data : undefined;
  const exportUrl = (format: string) => `/api/v1/reports/${code}/export${qs({ ...params, sort: f.sort, dir: f.dir, format })}`;
  const branchName = (c: string) => metaQ.data?.branches.find((b) => b.branchCode === c)?.branchName;
  const hasBranchName = !!out?.columns.some((c) => c.name === 'branch_name');
  // the customer ID shows under the name, so its own column is only kept when there is no name (exports keep both)
  const hasCustomerName = !!out?.columns.some((c) => c.name === 'customer_name');
  const shownColumns = (out?.columns ?? []).filter((c) => !(hasCustomerName && c.name === 'customer_code'));

  const renderCell = (col: { name: string; type: string }, row: Row): ReactNode => {
    const v = row[col.name];
    if (v === null || v === undefined) return <span className={r.muted}>{'—'}</span>;
    switch (col.name) {
      case 'status':
        return <StatusPill status={v as Status} />;
      case 'product':
        return <ProductTag product={String(v)} />;
      case 'application_number':
        return <span className={r.appNo}>{v}</span>;
      case 'customer_name':
        return <PersonCell name={String(v)} sub={row.customer_code ?? undefined} seed={seedOf(String(row.customer_code ?? v))} />;
      case 'branch_code':
        return hasBranchName ? (
          <span className={r.mono}>{v}</span>
        ) : (
          <span className={r.branch}>
            {branchName(String(v)) ?? v}
            <span className={r.branchCode}>{v}</span>
          </span>
        );
      case 'days_waiting':
        return (
          <span className={r.wait}>
            {v} day{Number(v) === 1 ? '' : 's'}
          </span>
        );
      case 'period':
        return <span className={r.num}>{formatPeriod(String(v))}</span>;
      case 'customer_code':
      case 'mobile_masked':
        return <span className={cx(r.mono, r.muted)}>{v}</span>;
    }
    if (isCount(col)) return <span className={r.num}>{Number(v)}</span>;
    if (col.type === 'decimal') return <Money value={String(v)} />;
    if (col.type === 'datetime') return <span className={r.when}>{formatDateTime(String(v), false)}</span>;
    if (col.type === 'date') return formatDate(String(v));
    return String(v);
  };

  const columns: Column<Row>[] = shownColumns.map((c, i) => ({
    key: c.name,
    header: colLabel(c.name),
    align: c.type === 'decimal' || isCount(c) ? 'right' : undefined,
    sortKey: info?.sortKeys.find((k) => k.toLowerCase().replaceAll('_', '') === c.name.toLowerCase().replaceAll('_', '')),
    render: (row) => renderCell(c, row),
    footer:
      out && Object.keys(out.totals).length
        ? i === 0
          ? 'Total'
          : out.totals[c.name] !== undefined
            ? isCount(c)
              ? <span className={r.num}>{Number(out.totals[c.name])}</span>
              : <Money value={out.totals[c.name]} strong />
            : ''
        : undefined,
  }));

  const groups = [...new Set(Object.values(REPORTS).map((x) => x.group))];
  const available = new Set((list.data ?? []).map((x) => x.code));
  const showFilters = !!info && info.parameters.filter((x) => x !== 'thresholdDays').length > 0;

  return (
    <>
      <PageHeader title="Reports" description="Ready-made registers and summaries. Filter and sort any report, then export it to CSV or Excel." />
      <div className={r.layout}>
        <nav className={r.picker} aria-label="Reports">
          {groups.map((g) => (
            <div key={g} style={{ display: 'contents' }}>
              <div className={r.group}>{g}</div>
              {Object.entries(REPORTS)
                .filter(([c, x]) => x.group === g && (!list.data || available.has(c)))
                .map(([c, x]) => (
                  <Link key={c} to={`/reports/${c}`} className={cx(r.item, c === code && r.itemOn)} aria-current={c === code ? 'page' : undefined}>
                    <span className={r.itemIcon} aria-hidden="true">
                      {x.icon}
                    </span>
                    <span className={r.itemText}>
                      <span className={r.itemTitle}>
                        {x.title}
                        <span className={r.code}>{x.short}</span>
                      </span>
                      <span className={r.itemDesc}>{x.desc}</span>
                    </span>
                  </Link>
                ))}
            </div>
          ))}
        </nav>

        <section className={r.card} aria-labelledby="report-title">
          <header className={r.head}>
            <div className={r.headMain}>
              <span className={r.headIcon} aria-hidden="true">
                {meta?.icon ?? <Sheet />}
              </span>
              <div>
                <h2 id="report-title" className={r.title}>
                  {meta?.title ?? code}
                  {meta && <span className={r.code}>{meta.short}</span>}
                </h2>
                <p className={r.desc}>
                  {meta?.desc ?? info?.title}
                  {out && (
                    <>
                      {' · '}
                      {out.totalRows} record{out.totalRows === 1 ? '' : 's'}
                    </>
                  )}
                </p>
              </div>
            </div>
            <div className={r.actions}>
              <Button size="sm" variant="ghost" icon={<Code2 />} onClick={() => setShowSql(true)} disabled={!out}>
                View SQL
              </Button>
              <AnchorButton size="sm" icon={<FileText />} href={exportUrl('csv')}>
                CSV
              </AnchorButton>
              <AnchorButton size="sm" icon={<FileSpreadsheet />} href={exportUrl('xlsx')}>
                Excel
              </AnchorButton>
              <Button size="sm" icon={<Printer />} onClick={() => window.print()}>
                Print
              </Button>
            </div>
          </header>

          {out && Object.keys(out.totals).length > 0 && (
            <div className={r.stats}>
              {Object.entries(out.totals).map(([k, v]) => (
                <div key={k} className={r.stat}>
                  <span className={r.statLabel}>{STAT_LABEL[k] ?? colLabel(k)}</span>
                  <span className={r.statValue}>{k.endsWith('_count') ? Number(v) : <Money value={v} />}</span>
                </div>
              ))}
            </div>
          )}

          {showFilters && info && (
            <div className={`${ui.filterBar} no-print`}>
              {info.parameters.includes('product') && (
                <Field label="Product" htmlFor="r-product">
                  <Select id="r-product" value={f.product} onChange={(e) => setF({ product: e.target.value })}>
                    <option value="">All products</option>
                    <option value="PERSONAL">Personal</option>
                    <option value="EDUCATION">Education</option>
                  </Select>
                </Field>
              )}
              {info.parameters.includes('status') && (
                <Field label="Status" htmlFor="r-status">
                  <Select id="r-status" value={f.status} onChange={(e) => setF({ status: e.target.value })}>
                    <option value="">All statuses</option>
                    {Object.entries(STATUS_LABEL).map(([k, v]) => (
                      <option key={k} value={k}>
                        {v}
                      </option>
                    ))}
                  </Select>
                </Field>
              )}
              {info.parameters.includes('branch') && (
                <Field label="Branch" htmlFor="r-branch">
                  <Select id="r-branch" value={f.branch} onChange={(e) => setF({ branch: e.target.value })}>
                    <option value="">All branches</option>
                    {metaQ.data?.branches.map((b) => (
                      <option key={b.branchCode} value={b.branchCode}>
                        {b.branchName}
                      </option>
                    ))}
                  </Select>
                </Field>
              )}
              {info.parameters.includes('from') && (
                <Field label={code.startsWith('R1') ? 'Submitted from' : 'From'} htmlFor="r-from">
                  <DateInput id="r-from" value={f.from} onChange={(v) => setF({ from: v })} />
                </Field>
              )}
              {info.parameters.includes('to') && (
                <Field label={code.startsWith('R1') ? 'Submitted to' : 'To'} htmlFor="r-to">
                  <DateInput id="r-to" value={f.to} onChange={(v) => setF({ to: v })} />
                </Field>
              )}
              {info.parameters.includes('granularity') && (
                <Field label="Group by" htmlFor="r-gran">
                  <Select id="r-gran" value={f.granularity || 'MONTHLY'} onChange={(e) => setF({ granularity: e.target.value })}>
                    <option value="DAILY">Day</option>
                    <option value="MONTHLY">Month</option>
                    <option value="QUARTERLY">Quarter (Indian FY)</option>
                  </Select>
                </Field>
              )}
              {info.parameters.includes('asOf') && (
                <Field label="As of" htmlFor="r-asof" hint="Defaults to the business date">
                  <DateInput id="r-asof" value={f.asOf} onChange={(v) => setF({ asOf: v })} />
                </Field>
              )}
            </div>
          )}

          {out && out.rows.length > 0 && <ReportChart out={out} />}

          {query.error ? (
            <div style={{ padding: 20 }}>
              <ErrorState error={query.error} onRetry={() => void query.refetch()} />
            </div>
          ) : (
            <div className={r.table}>
              <DataTable
                caption={meta?.title}
                rows={out?.rows}
                loading={!out}
                rowKey={(row) => JSON.stringify(row)}
                sort={f.sort ? { key: f.sort, dir: (f.dir || 'asc') as 'asc' | 'desc' } : undefined}
                onSort={(k) => setF({ sort: k, dir: f.sort === k && f.dir !== 'desc' ? 'desc' : 'asc' })}
                columns={columns}
                empty={<EmptyState title="No records for these filters">Clear a filter or widen the date range.</EmptyState>}
              />
              {out && out.info.code.startsWith('R1') && <Pagination page={page} size={50} total={out.totalRows} totalPages={Math.ceil(out.totalRows / 50)} onPage={(pg) => setF({ page: pg }, false)} />}
            </div>
          )}
        </section>
      </div>

      {showSql && out && (
        <Drawer title="SQL from sql/reports.sql" onClose={() => setShowSql(false)}>
          <div className={ui.stack}>
            <p className={ui.small + ' ' + ui.muted}>
              Exactly what was prepared for this view. Values are bound to the <span className="mono">?</span> placeholders in order; the sort column comes from the report&apos;s @SORT whitelist.
            </p>
            <pre className={p.sql}>{out.sql}</pre>
            <DataTable
              rows={out.parameters}
              rowKey={(x) => x.position}
              columns={[
                { key: 'p', header: '#', align: 'right', render: (x) => <span className="mono">{x.position}</span> },
                { key: 'n', header: 'Parameter', render: (x) => <span className="mono">{x.name}</span> },
                { key: 'v', header: 'Bound value', render: (x) => <span className="mono">{x.value}</span> },
              ]}
              empty={<EmptyState title="This report has no parameters" />}
            />
          </div>
        </Drawer>
      )}
    </>
  );
}

const PRODUCT_COLORS: Record<string, string> = { PERSONAL: '#1e4c7c', EDUCATION: '#c9a227' };
const PRODUCT_LABEL: Record<string, string> = { PERSONAL: 'Personal', EDUCATION: 'Education' };
const STATUS_COLORS: Record<string, string> = {
  DRAFT: '#566a7d',
  UNDER_REVIEW: '#a8821f',
  APPROVED: '#1e4c7c',
  DISBURSED: '#2e6b4f',
  CORE_BANKING_PUSH: '#27405a',
  EXIT: '#0e2a47',
  REJECTED: '#9b2c2c',
};
const GRID = '#e7e3da';
const TICK = { fontSize: 12, fill: '#566a7d' };
const TOOLTIP_STYLE = { borderRadius: 12, border: '1px solid #ded9cf', boxShadow: '0 12px 32px rgba(14,42,71,.14)', fontSize: 13 };

function ChartBox({ title, children }: { title: string; children: ReactNode }) {
  return (
    <div className={r.chartBox}>
      <div className={r.chartTitle}>{title}</div>
      <div className={r.chart}>{children}</div>
    </div>
  );
}

/** Stacked bars for pipelines, column/line for disbursement trends. Chart geometry only; numbers shown are exact strings. */
function ReportChart({ out }: { out: ReportOutput }) {
  const code = out.info.code;
  if (code === 'R2A_PRODUCT_PIPELINE') {
    const statuses = Array.from(new Set(out.rows.map((x) => String(x.status))));
    const data = ['PERSONAL', 'EDUCATION'].map((prod) => {
      const row: Record<string, string | number> = { product: PRODUCT_LABEL[prod] };
      out.rows.filter((x) => x.product === prod).forEach((x) => (row[String(x.status)] = Number(x.application_count)));
      return row;
    });
    return (
      <ChartBox title="Applications by product and status">
        <ResponsiveContainer width="100%" height="100%">
          <BarChart data={data} layout="vertical" margin={{ left: 10 }} barCategoryGap="28%">
            <CartesianGrid horizontal={false} stroke={GRID} strokeDasharray="4 4" />
            <XAxis type="number" allowDecimals={false} tick={TICK} axisLine={false} tickLine={false} />
            <YAxis type="category" dataKey="product" tick={{ ...TICK, fill: '#1b3c5e', fontWeight: 600 }} width={90} axisLine={false} tickLine={false} />
            <Tooltip cursor={{ fill: '#f2efe8' }} contentStyle={TOOLTIP_STYLE} />
            <Legend wrapperStyle={{ fontSize: 12 }} iconType="circle" />
            {statuses.map((st) => (
              <Bar key={st} dataKey={st} name={STATUS_LABEL[st as Status] ?? st} stackId="a" fill={STATUS_COLORS[st] ?? '#8fa1b3'} isAnimationActive={false} />
            ))}
          </BarChart>
        </ResponsiveContainer>
      </ChartBox>
    );
  }
  if (code === 'R2B_BRANCH_PIPELINE') {
    const branches = Array.from(new Set(out.rows.map((x) => String(x.branch_code))));
    const data = branches.map((b) => {
      const name = out.rows.find((x) => x.branch_code === b)?.branch_name;
      const row: Record<string, string | number> = { branch: name ? String(name) : b };
      out.rows.filter((x) => x.branch_code === b).forEach((x) => (row[String(x.product)] = Number(x.application_count)));
      return row;
    });
    return (
      <ChartBox title="Applications by branch and product">
        <ResponsiveContainer width="100%" height="100%">
          <BarChart data={data} barCategoryGap="30%">
            <CartesianGrid vertical={false} stroke={GRID} strokeDasharray="4 4" />
            <XAxis dataKey="branch" tick={{ ...TICK, fill: '#1b3c5e' }} axisLine={false} tickLine={false} />
            <YAxis allowDecimals={false} tick={TICK} axisLine={false} tickLine={false} width={40} />
            <Tooltip cursor={{ fill: '#f2efe8' }} contentStyle={TOOLTIP_STYLE} />
            <Legend wrapperStyle={{ fontSize: 12 }} iconType="circle" />
            {['PERSONAL', 'EDUCATION'].map((prod, i, all) => (
              <Bar key={prod} dataKey={prod} name={PRODUCT_LABEL[prod]} stackId="a" fill={PRODUCT_COLORS[prod]} radius={i === all.length - 1 ? [6, 6, 0, 0] : undefined} maxBarSize={44} isAnimationActive={false} />
            ))}
          </BarChart>
        </ResponsiveContainer>
      </ChartBox>
    );
  }
  if (code === 'R3A_DISBURSEMENT_SUMMARY' || code === 'R3B_BRANCH_DISBURSEMENT') {
    const summary = code === 'R3A_DISBURSEMENT_SUMMARY';
    const data = out.rows.map((x) => ({
      x: summary ? formatPeriod(String(x.period)) : String(x.branch_name ?? x.branch_code),
      amount: String(x.total_amount),
      value: Number(x.total_amount),
      count: Number(x.disbursement_count),
    }));
    const line = summary && data.length > 6;
    const Chart = line ? LineChart : BarChart;
    return (
      <ChartBox title={summary ? 'Disbursement trend' : 'Disbursement by branch'}>
        <ResponsiveContainer width="100%" height="100%">
          <Chart data={data}>
            <CartesianGrid vertical={false} stroke={GRID} strokeDasharray="4 4" />
            <XAxis dataKey="x" tick={{ ...TICK, fill: '#1b3c5e' }} axisLine={false} tickLine={false} />
            <YAxis tickFormatter={(v: number) => rupeesCompact(String(Math.round(v))).replace(/\s/g, '')} tick={TICK} width={64} axisLine={false} tickLine={false} />
            <Tooltip
              cursor={{ fill: '#f2efe8' }}
              contentStyle={TOOLTIP_STYLE}
              formatter={(_v, _n, item) => [`₹ ${formatIndian((item.payload as { amount: string }).amount)} (${(item.payload as { count: number }).count} loans)`, 'Disbursed']}
            />
            {line ? <Line dataKey="value" stroke="#1e4c7c" strokeWidth={2.5} dot={false} isAnimationActive={false} /> : <Bar dataKey="value" fill="#1e4c7c" radius={[6, 6, 0, 0]} maxBarSize={48} isAnimationActive={false} />}
          </Chart>
        </ResponsiveContainer>
      </ChartBox>
    );
  }
  return null;
}
