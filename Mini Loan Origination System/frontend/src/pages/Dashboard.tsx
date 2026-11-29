import { useEffect, useState, type ReactNode } from 'react';
import { Link, useNavigate, useSearchParams } from 'react-router-dom';
import { useQuery } from '@tanstack/react-query';
import {
  Archive,
  ArrowDownRight,
  ArrowRight,
  ArrowUpRight,
  ChartColumn,
  ChevronRight,
  CircleAlert,
  CircleCheck,
  CircleX,
  Clock,
  DatabaseZap,
  Download,
  FileText,
  Gauge,
  History,
  PencilLine,
  PieChart,
  Plus,
  Search,
  Send,
  SlidersHorizontal,
  SquareCheck,
  Wallet,
} from 'lucide-react';
import { Bar, BarChart, CartesianGrid, Cell, LabelList, ReferenceLine, ResponsiveContainer, Tooltip, XAxis, YAxis } from 'recharts';
import p from './pages.module.css';
import s from './Dashboard.module.css';
import { FoirMeter, PersonCell } from '../components/domain';
import { AnchorButton, ButtonLink, EmptyState, ErrorState, Money, PageHeader, Panel, Select, Skeleton, StatusPill, Tabs, TextInput, cx } from '../components/ui';
import { api, qs } from '../lib/api';
import { formatDate, formatDateTime, formatIndian, rupeesCompact, sumDecimals } from '../lib/format';
import { useAuth } from '../lib/auth';
import { useDebounced, useDocumentTitle, useMeta } from '../lib/hooks';
import type { ApplicationListItem, Page, Status, UtilityRun } from '../lib/types';
import { STATUS_LABEL, STATUS_ORDER } from '../lib/types';

interface AttentionItem {
  applicationId: number;
  applicationNumber: string;
  customerName: string;
  product: string;
  amount: string;
  status: Status;
  since: string | null;
  daysWaiting: number;
  note: string;
}
interface TrendRow {
  day: string;
  count: number;
  amount: string;
}
interface ActivityItem {
  history: { historyId: number; action: string; oldStatus: Status | null; newStatus: Status; performedBy: string; performedAt: string; remarks: string | null; applicationId: number };
  applicationNumber: string;
  customerName: string;
}
interface Dashboard {
  businessDate: string;
  pipeline: Array<{ status: Status; count: number; amount: string }>;
  attention: Record<'overdueReviews' | 'creditApprovalsPending' | 'approvedNotDisbursed' | 'corePushFailures', AttentionItem[]>;
  trend: TrendRow[];
  funnel: Array<{ name: string; count: number }>;
  rejectionReasons: Array<{ name: string; count: number }>;
  activity: ActivityItem[];
}
interface UtilityStatus {
  overdueReview: { nextRun: string | null; lastRun: UtilityRun | null; schedule: string };
  coreDataPush: { lastHeartbeat: string | null; lastRun: UtilityRun | null; schedule: string };
  exports: Array<{ name: string; sizeBytes: number; modifiedAt: string }>;
}

type TabKey = 'overview' | 'pipeline' | 'activity';
type Metric = 'amount' | 'count';

const STAGES: Array<{ status: Status; color: string; link: string }> = [
  { status: 'DRAFT', color: 'var(--st-draft)', link: '/applications?status=DRAFT' },
  { status: 'UNDER_REVIEW', color: 'var(--st-review)', link: '/applications?status=UNDER_REVIEW' },
  { status: 'APPROVED', color: 'var(--st-credit)', link: '/applications?status=APPROVED' },
  { status: 'DISBURSED', color: 'var(--st-disbursed)', link: '/applications?status=DISBURSED' },
  { status: 'CORE_BANKING_PUSH', color: 'var(--st-push)', link: '/core-banking' },
  { status: 'EXIT', color: 'var(--st-exit)', link: '/applications?status=EXIT' },
  { status: 'REJECTED', color: 'var(--st-rejected)', link: '/applications?status=REJECTED' },
];

const STATUS_ICON: Record<Status, typeof Clock> = {
  DRAFT: PencilLine,
  UNDER_REVIEW: Clock,
  APPROVED: CircleCheck,
  REJECTED: CircleX,
  DISBURSED: SquareCheck,
  CORE_BANKING_PUSH: Send,
  EXIT: Archive,
};
const STATUS_VAR: Record<Status, string> = {
  DRAFT: 'draft',
  UNDER_REVIEW: 'review',
  APPROVED: 'credit',
  REJECTED: 'rejected',
  DISBURSED: 'disbursed',
  CORE_BANKING_PUSH: 'push',
  EXIT: 'exit',
};

const REASON_LABEL: Record<string, string> = {
  AMOUNT_RANGE: 'Amount out of range',
  TENURE_RANGE: 'Tenure out of range',
  MIN_INCOME: 'Income below minimum',
  AGE_RANGE: 'Age outside 21-60',
  FOIR_LIMIT: 'FOIR above limit',
  CO_BORROWER: 'Co-borrower not allowed',
  REVIEWER_REJECTED: 'Rejected by reviewer',
  CREDIT_REJECTED: 'Rejected at credit approval',
};

const CHART = { bar: '#b9c6d4', track: '#f1eee7', grid: '#e7e3da', tick: '#566a7d' };

const compact = (v: string | number) => rupeesCompact(v).replace(/\s/g, '');

function ago(iso: string): string {
  const minutes = Math.round((Date.now() - new Date(iso).getTime()) / 60_000);
  if (minutes < 1) return 'Just now';
  if (minutes < 60) return `${minutes} min ago`;
  const hours = Math.round(minutes / 60);
  if (hours < 24) return `${hours} hr ago`;
  const days = Math.round(hours / 24);
  if (days < 30) return `${days} day${days === 1 ? '' : 's'} ago`;
  return formatDate(iso);
}

function lastUpdated(a: ApplicationListItem): string {
  return [a.creditApprovedAt, a.decidedAt, a.submittedAt, a.createdAt].filter((x): x is string => !!x).sort().at(-1) ?? a.createdAt;
}

/** Second half of the 30-day window against the first half, so the change uses only data the API returns. */
function halfOverHalf(trend: TrendRow[]): number | null {
  const mid = Math.floor(trend.length / 2);
  const prev = Number(sumDecimals(trend.slice(0, mid).map((t) => t.amount)));
  const cur = Number(sumDecimals(trend.slice(mid).map((t) => t.amount)));
  if (prev === 0) return null;
  return ((cur - prev) / prev) * 100;
}

export function DashboardPage() {
  useDocumentTitle('Dashboard');
  const { user, hasRole } = useAuth();
  const meta = useMeta();
  const [params, setParams] = useSearchParams();
  const tab = (['pipeline', 'activity'].includes(params.get('tab') ?? '') ? params.get('tab') : 'overview') as TabKey;
  const q = useQuery({ queryKey: ['dashboard'], queryFn: () => api.get<Dashboard>('/api/v1/dashboard'), refetchInterval: 60_000 });
  const d = q.data;
  const branch = meta.data?.branches.find((b) => b.branchCode === user?.branchCode);
  const businessDate = d?.businessDate ?? meta.data?.businessDate.businessDate;

  return (
    <>
      <PageHeader
        title={`Good to see you, ${user?.fullName.split(' ')[0] ?? ''}`.trim()}
        description={
          <>
            {branch?.branchName ?? 'All branches'}
            {businessDate && <> {'·'} Business date {formatDate(businessDate)}</>}
          </>
        }
        actions={
          <>
            <AnchorButton href="/api/v1/reports/R2A_PRODUCT_PIPELINE/export?format=xlsx" icon={<Download />} download>
              Export report
            </AnchorButton>
            {hasRole('LOAN_OFFICER') && (
              <ButtonLink to="/applications/new" variant="primary" icon={<Plus />}>
                New application
              </ButtonLink>
            )}
          </>
        }
      />
      <div className={s.tabs}>
        <Tabs<TabKey>
          tabs={[
            { key: 'overview', label: 'Overview' },
            { key: 'pipeline', label: 'Pipeline' },
            { key: 'activity', label: 'Activity' },
          ]}
          active={tab}
          onChange={(k) => setParams(k === 'overview' ? {} : { tab: k }, { replace: true })}
        />
      </div>

      {q.error ? (
        <ErrorState error={q.error} onRetry={() => void q.refetch()} />
      ) : tab === 'overview' ? (
        <Overview d={d} />
      ) : tab === 'pipeline' ? (
        <PipelineTab d={d} />
      ) : (
        <ActivityTab d={d} />
      )}

      <footer className={s.statusBar}>
        <Link to="/utilities" className={cx(s.core, meta.data?.corePushHealthy === false && s.coreBad)}>
          {meta.data?.corePushHealthy === false ? <CircleAlert aria-hidden="true" /> : <CircleCheck aria-hidden="true" />}
          {meta.data?.corePushHealthy === false ? 'Core banking push stalled' : 'Core banking connected'}
        </Link>
        {q.dataUpdatedAt > 0 && <span>Last synced {new Date(q.dataUpdatedAt).toLocaleTimeString('en-IN', { hour: '2-digit', minute: '2-digit' })}</span>}
      </footer>
    </>
  );
}

/* overview */
function Overview({ d }: { d: Dashboard | undefined }) {
  const { hasRole } = useAuth();
  const byStatus = Object.fromEntries((d?.pipeline ?? []).map((x) => [x.status, x]));
  const n = (st: Status) => byStatus[st]?.count ?? 0;
  const canReview = hasRole('REVIEWER', 'AUDITOR', 'ADMIN');
  const canCredit = hasRole('CREDIT_OFFICER', 'AUDITOR', 'ADMIN');
  const canDisburse = hasRole('DISBURSEMENT_OFFICER', 'AUDITOR', 'ADMIN');
  const disbursedAmount = d ? sumDecimals(d.trend.map((t) => t.amount)) : '0';
  const disbursedCount = d ? d.trend.reduce((a, t) => a + t.count, 0) : 0;
  const overdue = d?.attention.overdueReviews.length ?? 0;
  const change = d ? halfOverHalf(d.trend) : null;

  return (
    <>
      <section className={s.kpis} aria-label="Key figures">
        <Kpi to="/applications" icon={<FileText />} tone="accent" label="Active applications" value={d && String(n('DRAFT') + n('UNDER_REVIEW') + n('APPROVED'))}>
          <span className={s.note}>
            {n('DRAFT')} draft {'·'} {n('UNDER_REVIEW')} review {'·'} {n('APPROVED')} approved
          </span>
        </Kpi>
        <Kpi to={canReview ? '/review' : '/applications?status=UNDER_REVIEW'} icon={<Clock />} tone="saffron" label="Pending review" value={d && String(n('UNDER_REVIEW'))}>
          <span className={cx(s.badge, overdue ? s.badgeWarn : s.badgeOk)}>{overdue ? `${overdue} overdue` : 'None overdue'}</span>
          <span className={s.note}>past the review threshold</span>
        </Kpi>
        <Kpi to={canCredit ? '/credit' : '/applications?status=APPROVED'} icon={<CircleCheck />} tone="rose" label="Approved amount" value={d && compact(byStatus.APPROVED?.amount ?? '0')}>
          <span className={s.badge}>{d?.attention.approvedNotDisbursed.length ?? 0} ready</span>
          <span className={s.note}>awaiting disbursement</span>
        </Kpi>
        <Kpi to="/applications?status=DISBURSED" icon={<Wallet />} tone="stone" label="Disbursed, last 30 days" value={d && compact(disbursedAmount)}>
          {change === null ? (
            <span className={s.badge}>{disbursedCount} loans</span>
          ) : (
            <span className={cx(s.badge, change >= 0 ? s.badgeOk : s.badgeBad)}>
              {change >= 0 ? <ArrowUpRight aria-hidden="true" /> : <ArrowDownRight aria-hidden="true" />}
              {Math.abs(change).toFixed(1)}%
            </span>
          )}
          <span className={s.note}>{change === null ? 'in the window' : 'vs previous 15 days'}</span>
        </Kpi>
      </section>

      <div className={s.rowMain}>
        <TrendCard d={d} total={disbursedAmount} count={disbursedCount} />
        <section className={s.card} aria-labelledby="priority-title">
          <header className={s.cardHead}>
            <CardTitle id="priority-title" icon={<CircleAlert />}>
              Priority work
            </CardTitle>
            {d && <span className={s.openPill}>{Object.values(d.attention).reduce((a, l) => a + l.length, 0)} open</span>}
          </header>
          <ul className={s.priority}>
            <PriorityRow to={canReview ? '/review' : '/applications?status=UNDER_REVIEW'} icon={<Clock />} tone="saffron" title="Overdue reviews" sub="Past review threshold" count={d?.attention.overdueReviews.length} />
            <PriorityRow to={canCredit ? '/credit' : '/applications?status=APPROVED'} icon={<CircleCheck />} tone="accent" title="Credit decisions" sub="Ready for approval" count={d?.attention.creditApprovalsPending.length} />
            <PriorityRow to={canDisburse ? '/disbursement' : '/applications?status=APPROVED'} icon={<Wallet />} tone="rose" title="Ready to disburse" sub="Credit approved, not paid out" count={d?.attention.approvedNotDisbursed.length} />
            <PriorityRow to="/core-banking" icon={<DatabaseZap />} tone="stone" title="Failed core transfers" sub="Retry required" count={d?.attention.corePushFailures.length} />
          </ul>
          <Link to="/applications" className={s.viewAll}>
            View all applications <ArrowRight aria-hidden="true" />
          </Link>
        </section>
      </div>

      <div className={s.rowThree}>
        <PipelineMix d={d} />
        <ConversionGauge d={d} />
        <RecentActivity d={d} />
      </div>

      <RecentApplications />
    </>
  );
}

type Tone = 'accent' | 'saffron' | 'rose' | 'stone';

function CardTitle({ id, icon, children }: { id: string; icon: ReactNode; children: ReactNode }) {
  return (
    <h2 id={id} className={s.cardTitle}>
      <span className={s.cardIcon} aria-hidden="true">
        {icon}
      </span>
      {children}
    </h2>
  );
}

function Kpi({ to, icon, tone, label, value, children }: { to: string; icon: ReactNode; tone: Tone; label: string; value: string | undefined; children: ReactNode }) {
  return (
    <Link to={to} className={s.kpi}>
      <span className={s.kpiTop}>
        <span className={cx(s.chip, s[tone])} aria-hidden="true">
          {icon}
        </span>
        <span className={s.kpiLabel}>{label}</span>
        <ArrowUpRight className={s.kpiGo} aria-hidden="true" />
      </span>
      <span className={s.kpiValue}>{value ?? <Skeleton width={90} height={34} />}</span>
      <span className={s.kpiSub}>{value === undefined ? <Skeleton width={150} /> : children}</span>
    </Link>
  );
}

function PriorityRow({ to, icon, tone, title, sub, count }: { to: string; icon: ReactNode; tone: Tone; title: string; sub: string; count: number | undefined }) {
  return (
    <li>
      <Link to={to} className={s.priorityRow}>
        <span className={cx(s.chip, s[tone])} aria-hidden="true">
          {icon}
        </span>
        <span className={s.priorityText}>
          <span className={s.priorityTitle}>{title}</span>
          <span className={s.prioritySub}>{sub}</span>
        </span>
        <span className={cx(s.priorityCount, count === 0 && s.zero)}>{count ?? <Skeleton width={16} />}</span>
        <ChevronRight className={s.chevron} aria-hidden="true" />
      </Link>
    </li>
  );
}

type Grouping = 'daily' | 'weekly';
interface Bucket {
  key: string;
  label: string;
  tip: string;
  amount: string;
  count: number;
  value: number;
}

// "₹8.0L" reads like a measurement error; whole lakhs/crores drop the ".0"
const shortRupees = (v: string | number) => compact(v).replace(/\.0(?=\s?(L|Cr))/, '');
const shortDay = (iso: string) => formatDate(iso).slice(0, 6).trim();

function bucketsFor(trend: TrendRow[], grouping: Grouping, metric: Metric): Bucket[] {
  const make = (from: TrendRow, to: TrendRow, rows: TrendRow[]): Bucket => {
    const amount = sumDecimals(rows.map((r) => r.amount));
    const count = rows.reduce((a, r) => a + r.count, 0);
    const single = from.day === to.day;
    return {
      key: from.day,
      label: shortDay(from.day),
      tip: single ? formatDate(from.day) : `${shortDay(from.day)} – ${shortDay(to.day)}`,
      amount,
      count,
      value: metric === 'amount' ? Number(amount) : count,
    };
  };
  if (grouping === 'daily') return trend.map((t) => make(t, t, [t]));
  // weeks counted back from the latest day, so the newest bar is always a full week
  const out: Bucket[] = [];
  for (let end = trend.length - 1; end >= 0; end -= 7) {
    const start = Math.max(0, end - 6);
    out.unshift(make(trend[start], trend[end], trend.slice(start, end + 1)));
  }
  return out;
}

function TrendTooltip({ active, payload, metric }: { active?: boolean; payload?: Array<{ payload: Bucket }>; metric: Metric }) {
  if (!active || !payload?.length) return null;
  const b = payload[0].payload;
  return (
    <div className={s.tip}>
      <div className={s.tipDate}>{b.tip}</div>
      <div className={s.tipValue}>
        <span className={s.tipDot} aria-hidden="true" />
        {metric === 'amount' ? `₹ ${formatIndian(b.amount)}` : `${b.count} loan${b.count === 1 ? '' : 's'}`}
      </div>
      {metric === 'amount' && (
        <div className={s.tipMuted}>
          {b.count} loan{b.count === 1 ? '' : 's'} disbursed
        </div>
      )}
    </div>
  );
}

/** Figures are shown at their real value straight away; the console carries no motion. */
function useCountUp(target: number): number {
  return target;
}

function CountUp({ value, format }: { value: number; format: (v: number) => string }) {
  const v = useCountUp(value);
  return <>{format(v)}</>;
}

type BarShape = { x: number; y: number; width: number; height: number; index: number; fill: string };

function roundedBar(x: number, y: number, w: number, h: number, radius: number): string {
  if (w <= 0 || h <= 0) return '';
  const r = Math.min(radius, w / 2, h / 2);
  return `M${x + r},${y}H${x + w - r}Q${x + w},${y} ${x + w},${y + r}V${y + h - r}Q${x + w},${y + h} ${x + w - r},${y + h}H${x + r}Q${x},${y + h} ${x},${y + h - r}V${y + r}Q${x},${y} ${x + r},${y}Z`;
}

function TrendCard({ d, total, count }: { d: Dashboard | undefined; total: string; count: number }) {
  const [metric, setMetric] = useState<Metric>('amount');
  const [grouping, setGrouping] = useState<Grouping>('daily');
  const [hover, setHover] = useState<number | null>(null);
  // while the bars rise, the value pill waits so it lands on a finished bar
  const [intro, setIntro] = useState(true);
  const loaded = !!d;
  useEffect(() => {
    setIntro(true);
    const t = window.setTimeout(() => setIntro(false), 1100);
    return () => window.clearTimeout(t);
  }, [grouping, metric, loaded]);
  const rows = d ? bucketsFor(d.trend, grouping, metric) : [];
  const peak = rows.reduce((best, r, i) => (r.value > (rows[best]?.value ?? -1) ? i : best), 0);
  const active = hover ?? peak;
  const avg = rows.length ? rows.reduce((a, r) => a + r.value, 0) / rows.length : 0;
  const maxValue = rows.reduce((m, r) => Math.max(m, r.value), 0);
  // whole-number counts: one tick per loan up to the peak, otherwise the axis pads out to 4 and squashes the bars
  const yTicks = metric === 'count' ? Math.min(5, Math.max(2, maxValue + 1)) : 5;
  const fmt = (v: number) => (metric === 'amount' ? shortRupees(String(Math.round(v))) : String(Math.round(v * 10) / 10));
  const per = grouping === 'daily' ? 'day' : 'week';
  const summary =
    rows.length > 0
      ? `${metric === 'amount' ? 'Amount' : 'Number of loans'} disbursed per ${per} over the last 30 days. Peak ${fmt(rows[peak].value)} (${rows[peak].tip}), average ${fmt(avg)} per ${per}.`
      : undefined;

  return (
    <section className={cx(s.card, s.trendCard)} aria-labelledby="trend-title">
      <header className={s.cardHead}>
        <CardTitle id="trend-title" icon={<ChartColumn />}>
          Disbursement trend
        </CardTitle>
        <div className={s.trendControls}>
          <div className={s.seg} role="group" aria-label="Group bars by">
            {(['daily', 'weekly'] as const).map((g) => (
              <button
                key={g}
                type="button"
                className={cx(s.segBtn, grouping === g && s.segOn)}
                aria-pressed={grouping === g}
                onClick={() => {
                  setGrouping(g);
                  setHover(null);
                }}
              >
                {g === 'daily' ? 'Daily' : 'Weekly'}
              </button>
            ))}
          </div>
          <Select value={metric} onChange={(e) => setMetric(e.target.value as Metric)} aria-label="Chart measure" className={s.miniSelect}>
            <option value="amount">Amount</option>
            <option value="count">Loans</option>
          </Select>
        </div>
      </header>
      <div className={s.trendHead}>
        <span className={s.bigNumber}>
          {d ? <CountUp key={metric} value={metric === 'amount' ? Number(total) : count} format={(v) => (metric === 'amount' ? shortRupees(String(Math.round(v))) : String(Math.round(v)))} /> : <Skeleton width={110} height={34} />}
        </span>
        <span className={s.note}>
          {metric === 'amount' ? `${count} loans in the last 30 days` : 'loans in the last 30 days'}
          {d && avg > 0 && <>{` · avg ${fmt(avg)} per ${per}`}</>}
        </span>
      </div>
      <div className={s.chart} role="img" aria-label={summary}>
        {d ? (
          d.trend.some((t) => t.count > 0) ? (
            <ResponsiveContainer width="100%" height="100%">
              <BarChart
                key={`${grouping}-${metric}`}
                data={rows}
                margin={{ top: 30, right: 56, bottom: 0, left: 0 }}
                barCategoryGap={grouping === 'daily' ? '28%' : '34%'}
                onMouseMove={(e) => setHover(typeof e?.activeTooltipIndex === 'number' ? e.activeTooltipIndex : null)}
                onMouseLeave={() => setHover(null)}
              >
                <CartesianGrid vertical={false} stroke={CHART.grid} strokeDasharray="4 4" />
                <XAxis dataKey="label" tick={{ fontSize: 12, fill: CHART.tick }} interval={grouping === 'daily' ? 'preserveStartEnd' : 0} minTickGap={36} axisLine={false} tickLine={false} tickMargin={8} />
                <YAxis tickFormatter={fmt} allowDecimals={false} tick={{ fontSize: 12, fill: CHART.tick }} width={metric === 'amount' ? 56 : 32} axisLine={false} tickLine={false} tickCount={yTicks} domain={metric === 'count' ? [0, Math.max(1, maxValue)] : [0, 'auto']} />
                <Tooltip cursor={false} content={<TrendTooltip metric={metric} />} isAnimationActive={false} />
                {avg > 0 && (
                  <ReferenceLine
                    y={avg}
                    stroke="#c9a227"
                    strokeDasharray="5 5"
                    strokeWidth={1.5}
                    ifOverflow="extendDomain"
                    className={s.avgLine}
                    label={{ value: `avg ${fmt(avg)}`, position: 'right', fill: '#745c0f', fontSize: 11, fontWeight: 700 }}
                  />
                )}
                <Bar
                  dataKey="value"
                  maxBarSize={grouping === 'daily' ? 22 : 64}
                  background={{ fill: CHART.track, radius: 8 }}
                  isAnimationActive={false}
                  shape={(props: unknown) => {
                    const b = props as BarShape;
                    const path = roundedBar(b.x, b.y, b.width, b.height, 8);
                    const on = b.index === active;
                    return (
                      <path d={path} fill={b.fill} className={cx(s.bar, on && s.barOn)} />
                    );
                  }}
                >
                  {rows.map((r, i) => (
                    <Cell key={r.key} fill={i === active ? '#1e4c7c' : CHART.bar} />
                  ))}
                  <LabelList
                    dataKey="value"
                    content={(props) => {
                      const { x, y, width, index } = props as { x: number; y: number; width: number; index: number };
                      if (index !== active || !rows[index]?.value) return null;
                      const text = fmt(rows[index].value);
                      const w = text.length * 7 + 16;
                      return (
                        <g key={`pill-${index}`} pointerEvents="none" className={cx(s.pill, intro && s.pillIntro)}>
                          <rect x={x + width / 2 - w / 2} y={y - 30} width={w} height={22} rx={7} fill="#0e2a47" />
                          <text x={x + width / 2} y={y - 15} textAnchor="middle" fontSize={12} fontWeight={700} fill="#fff">
                            {text}
                          </text>
                        </g>
                      );
                    }}
                  />
                </Bar>
              </BarChart>
            </ResponsiveContainer>
          ) : (
            <EmptyState title="No disbursements in the last 30 days">Disbursed loans appear here by business date.</EmptyState>
          )
        ) : (
          <Skeleton height={220} />
        )}
      </div>
    </section>
  );
}

function PipelineMix({ d }: { d: Dashboard | undefined }) {
  const rows = STAGES.map((st) => ({ ...st, count: d?.pipeline.find((x) => x.status === st.status)?.count ?? 0 }));
  const total = rows.reduce((a, r) => a + r.count, 0);
  return (
    <section className={s.card} aria-labelledby="mix-title">
      <header className={s.cardHead}>
        <CardTitle id="mix-title" icon={<PieChart />}>
          Pipeline mix
        </CardTitle>
        <Link to="/?tab=pipeline" className={s.cardLink}>
          Details
        </Link>
      </header>
      <div className={s.cardBody}>
        <div className={s.bigNumber}>{d ? total : <Skeleton width={60} height={34} />}</div>
        <div className={s.note}>applications across all stages</div>
        <div className={s.segBar} aria-hidden="true">
          {total > 0 &&
            rows
              .filter((r) => r.count > 0)
              .map((r) => <span key={r.status} style={{ flexGrow: r.count, background: r.color }} title={`${STATUS_LABEL[r.status]}: ${r.count}`} />)}
        </div>
        <ul className={s.legend}>
          {rows.map((r) => (
            <li key={r.status}>
              <Link to={r.link}>
                <span className={s.legendDot} style={{ background: r.color }} aria-hidden="true" />
                <span className={s.legendName}>{STATUS_LABEL[r.status]}</span>
                <span className={s.legendCount}>{r.count}</span>
                <span className={s.legendPct}>{total ? Math.round((r.count / total) * 100) : 0}%</span>
              </Link>
            </li>
          ))}
        </ul>
      </div>
    </section>
  );
}

function ConversionGauge({ d }: { d: Dashboard | undefined }) {
  const step = (name: string) => d?.funnel.find((f) => f.name.toLowerCase() === name)?.count ?? 0;
  const submitted = step('submitted');
  const pct = (v: number) => (submitted ? Math.round((v / submitted) * 100) : 0);
  const value = pct(step('disbursed'));
  const r = 80;
  const arc = `M ${100 - r} 100 A ${r} ${r} 0 0 1 ${100 + r} 100`;
  return (
    <section className={s.card} aria-labelledby="conv-title">
      <header className={s.cardHead}>
        <CardTitle id="conv-title" icon={<Gauge />}>
          Conversion health
        </CardTitle>
      </header>
      <div className={s.cardBody}>
        <div className={s.gaugeWrap}>
          <svg viewBox="0 0 200 112" className={s.gauge} role="img" aria-label={d ? `${value}% of submitted applications reached disbursement` : 'Loading'}>
            <path d={arc} fill="none" stroke="#e7e3da" strokeWidth="20" strokeLinecap="round" />
            {d && value > 0 && (
              <path d={arc} fill="none" stroke="#1e4c7c" strokeWidth="20" strokeLinecap="round" pathLength={100} strokeDasharray={`${value} 100`} className={s.gaugeFill} />
            )}
          </svg>
          <div className={s.gaugeValue}>
            <span className={s.bigNumber}>{d ? `${value}%` : <Skeleton width={60} height={34} />}</span>
            <span className={s.note}>reached disbursement</span>
          </div>
        </div>
        <dl className={s.convStats}>
          <div>
            <dt>Passed eligibility</dt>
            <dd>{d ? `${pct(step('passed eligibility'))}%` : '—'}</dd>
          </div>
          <div>
            <dt>Reviewer approved</dt>
            <dd>{d ? `${pct(step('reviewer approved'))}%` : '—'}</dd>
          </div>
          <div>
            <dt>Credit approved</dt>
            <dd>{d ? `${pct(step('credit approved'))}%` : '—'}</dd>
          </div>
        </dl>
        <p className={s.footNote}>Share of {submitted} submitted applications reaching each step.</p>
      </div>
    </section>
  );
}

function RecentActivity({ d }: { d: Dashboard | undefined }) {
  return (
    <section className={s.card} aria-labelledby="act-title">
      <header className={s.cardHead}>
        <CardTitle id="act-title" icon={<History />}>
          Recent activity
        </CardTitle>
        <Link to="/?tab=activity" className={s.cardLink}>
          View all
        </Link>
      </header>
      {d ? (
        d.activity.length ? (
          <ul className={s.activity}>
            {d.activity.slice(0, 6).map((a) => {
              const Icon = STATUS_ICON[a.history.newStatus];
              const v = STATUS_VAR[a.history.newStatus];
              return (
                <li key={a.history.historyId}>
                  <Link to={`/applications/${a.history.applicationId}`} className={s.activityRow}>
                    <span className={s.activityIcon} style={{ background: `var(--st-${v}-bg)`, color: `var(--st-${v})` }} aria-hidden="true">
                      <Icon />
                    </span>
                    <span className={s.activityText}>
                      <span className={s.activityTitle}>{a.customerName}</span>
                      <span className={s.activitySub}>
                        {a.history.action.replaceAll('_', ' ').toLowerCase()} by {a.history.performedBy}
                      </span>
                    </span>
                    <span className={s.activityMeta}>
                      <span style={{ color: `var(--st-${v}-text)` }}>{STATUS_LABEL[a.history.newStatus]}</span>
                      <span className={s.activityTime} title={formatDateTime(a.history.performedAt)}>
                        {ago(a.history.performedAt)}
                      </span>
                    </span>
                  </Link>
                </li>
              );
            })}
          </ul>
        ) : (
          <EmptyState title="No activity yet" />
        )
      ) : (
        <div className={s.cardBody}>
          <Skeleton height={200} />
        </div>
      )}
    </section>
  );
}

function RecentApplications() {
  const navigate = useNavigate();
  const meta = useMeta();
  const [text, setText] = useState('');
  const [status, setStatus] = useState('');
  const [product, setProduct] = useState('');
  const dq = useDebounced(text.trim(), 300);
  const list = useQuery({
    queryKey: ['dashboard-recent', dq, status, product],
    queryFn: () => api.get<Page<ApplicationListItem>>(`/api/v1/applications${qs({ q: dq, status, product, sort: 'createdAt', dir: 'desc', page: 0, size: 6 })}`),
    placeholderData: (prev) => prev,
  });
  const rows = list.data?.items;

  return (
    <section className={cx(s.card, s.apps)} aria-labelledby="recent-apps">
      <header className={s.cardHead}>
        <CardTitle id="recent-apps" icon={<FileText />}>
          Latest applications
        </CardTitle>
        <Link to="/applications" className={s.cardLink}>
          See all
        </Link>
      </header>
      <div className={s.filters}>
        <label className={s.searchBox}>
          <Search aria-hidden="true" />
          <span className="visually-hidden">Find an application</span>
          <TextInput value={text} onChange={(e) => setText(e.target.value)} placeholder="Find an application" />
        </label>
        <Select value={status} onChange={(e) => setStatus(e.target.value)} aria-label="Status" className={s.filterSelect}>
          <option value="">All statuses</option>
          {[...STATUS_ORDER, 'REJECTED' as Status].map((st) => (
            <option key={st} value={st}>
              {STATUS_LABEL[st]}
            </option>
          ))}
        </Select>
        <Select value={product} onChange={(e) => setProduct(e.target.value)} aria-label="Product" className={s.filterSelect}>
          <option value="">All products</option>
          <option value="PERSONAL">Personal</option>
          <option value="EDUCATION">Education</option>
        </Select>
        <Link to={`/applications${qs({ q: dq, status, product })}`} className={s.iconLink} aria-label="More filters in Applications" title="More filters">
          <SlidersHorizontal />
        </Link>
      </div>
      {list.error ? (
        <div className={s.cardBody}>
          <ErrorState error={list.error} onRetry={() => void list.refetch()} />
        </div>
      ) : (
        <div className={s.tableWrap}>
          <table className={s.table}>
            <thead>
              <tr>
                <th scope="col">Application</th>
                <th scope="col">Customer</th>
                <th scope="col">Product</th>
                <th scope="col" className={s.right}>
                  Amount
                </th>
                <th scope="col">FOIR</th>
                <th scope="col">Status</th>
                <th scope="col">Updated</th>
                <th scope="col">
                  <span className="visually-hidden">Open</span>
                </th>
              </tr>
            </thead>
            <tbody aria-busy={list.isFetching || undefined}>
              {!rows
                ? [0, 1, 2, 3].map((i) => (
                    <tr key={i}>
                      <td colSpan={8}>
                        <Skeleton />
                      </td>
                    </tr>
                  ))
                : rows.map((a) => {
                    const updated = lastUpdated(a);
                    return (
                      <tr key={a.id} className={s.row} onClick={() => navigate(`/applications/${a.id}`)}>
                        <td>
                          <Link to={`/applications/${a.id}`} className={cx('mono', s.appNo)} onClick={(e) => e.stopPropagation()}>
                            {a.applicationNumber}
                          </Link>
                        </td>
                        <td>
                          <PersonCell name={a.customerName} seed={a.customerId} />
                        </td>
                        <td>{a.product === 'PERSONAL' ? 'Personal' : 'Education'}</td>
                        <td className={s.right}>
                          <Money value={a.requestedAmount} />
                        </td>
                        <td>
                          <FoirMeter foir={a.foirPercentage} limit={meta.data?.products[a.product]?.maxFoirPercent} />
                        </td>
                        <td>
                          <StatusPill status={a.status} />
                        </td>
                        <td className={s.muted} title={formatDateTime(updated)}>
                          {ago(updated)}
                        </td>
                        <td className={s.chevCell}>
                          <ChevronRight aria-hidden="true" />
                        </td>
                      </tr>
                    );
                  })}
            </tbody>
          </table>
          {rows && rows.length === 0 && <EmptyState title="No applications match these filters" />}
        </div>
      )}
      {rows && rows.length > 0 && (
        <p className={s.tableFoot}>
          Showing {rows.length} of {list.data?.total ?? rows.length} application{(list.data?.total ?? rows.length) === 1 ? '' : 's'}, newest first
        </p>
      )}
    </section>
  );
}

/* pipeline */
function PipelineTab({ d }: { d: Dashboard | undefined }) {
  const byStatus = Object.fromEntries((d?.pipeline ?? []).map((x) => [x.status, x]));
  return (
    <>
      <nav className={p.pipeline} aria-label="Pipeline by stage">
        {STAGES.map((st) => (
          <Link key={st.status} to={st.link} className={p.stage} style={{ ['--bar' as string]: st.color }}>
            <span className={p.stageName}>{STATUS_LABEL[st.status]}</span>
            <span className={p.stageCount}>{d ? byStatus[st.status]?.count ?? 0 : <Skeleton width={40} height={26} />}</span>
            <span className={p.stageAmt}>{d ? <Money value={byStatus[st.status]?.amount ?? '0'} /> : <Skeleton width={90} />}</span>
          </Link>
        ))}
      </nav>
      <div className={p.twoCol}>
        <Panel title="Approval funnel" sub="Applications reaching each step" flush>
          {d ? (
            <ul className={s.funnel}>
              {d.funnel.map((f) => {
                const top = d.funnel[0]?.count || 1;
                return (
                  <li key={f.name}>
                    <span className={s.funnelName}>{f.name}</span>
                    <span className={s.funnelTrack} aria-hidden="true">
                      <span className={s.funnelBar} style={{ width: `${(f.count / top) * 100}%` }} />
                    </span>
                    <span className={cx('mono', s.funnelCount)}>{f.count}</span>
                  </li>
                );
              })}
            </ul>
          ) : (
            <div style={{ padding: 16 }}>
              <Skeleton height={160} />
            </div>
          )}
        </Panel>
        <Panel title="Top rejection reasons" sub="All time">
          <div style={{ height: 220 }}>
            {d && d.rejectionReasons.length > 0 ? (
              <ResponsiveContainer width="100%" height="100%">
                <BarChart layout="vertical" data={d.rejectionReasons.map((r) => ({ ...r, label: REASON_LABEL[r.name] ?? r.name }))} margin={{ left: 0, right: 12 }}>
                  <XAxis type="number" allowDecimals={false} hide />
                  <YAxis type="category" dataKey="label" width={170} tick={{ fontSize: 12, fill: '#1b3c5e' }} axisLine={false} tickLine={false} />
                  <Tooltip cursor={{ fill: '#f2efe8' }} formatter={(v: number) => [v, 'Applications']} />
                  <Bar dataKey="count" fill="#1e4c7c" radius={[0, 6, 6, 0]} maxBarSize={16} isAnimationActive={false} />
                </BarChart>
              </ResponsiveContainer>
            ) : d ? (
              <EmptyState title="No rejections yet" />
            ) : (
              <Skeleton height={200} />
            )}
          </div>
        </Panel>
      </div>
    </>
  );
}

/* activity */
function ActivityTab({ d }: { d: Dashboard | undefined }) {
  const util = useQuery({ queryKey: ['utilities-status'], queryFn: () => api.get<UtilityStatus>('/api/v1/utilities/status'), refetchInterval: 30_000 });
  return (
    <div className={s.activityGrid}>
      <Panel title="Recent activity" sub="Latest status changes across applications" flush>
        {d ? (
          d.activity.length ? (
            <ul className={p.feed}>
              {d.activity.map((a) => (
                <li key={a.history.historyId} className={p.feedItem}>
                  <Link to={`/applications/${a.history.applicationId}`} className="mono">
                    {a.applicationNumber}
                  </Link>{' '}
                  <span style={{ color: 'var(--muted)' }}>{a.customerName}</span>
                  <div style={{ color: 'var(--ink-2)' }}>
                    {a.history.action.replaceAll('_', ' ').toLowerCase()} {'·'} {a.history.oldStatus ? STATUS_LABEL[a.history.oldStatus] : 'New'} {'→'} {STATUS_LABEL[a.history.newStatus]}{' '}
                    <span style={{ color: 'var(--muted)' }}>
                      by <span className="mono">{a.history.performedBy}</span>, {formatDateTime(a.history.performedAt)}
                    </span>
                  </div>
                </li>
              ))}
            </ul>
          ) : (
            <EmptyState title="No activity yet" />
          )
        ) : (
          <div style={{ padding: 16 }}>
            <Skeleton height={140} />
          </div>
        )}
      </Panel>

      <Panel title="Utilities" actions={<Link to="/utilities" className={s.cardLink}>Open</Link>} flush>
        {util.error ? (
          <div style={{ padding: 12 }}>
            <ErrorState error={util.error} />
          </div>
        ) : (
          <div className={p.utilCard}>
            <div className={p.utilCell}>
              <div className={s.utilLabel}>Overdue Review, last run</div>
              <div>{util.data?.overdueReview.lastRun ? formatDateTime(util.data.overdueReview.lastRun.startedAt) : 'Not run yet'}</div>
            </div>
            <div className={p.utilCell}>
              <div className={s.utilLabel}>Next scheduled</div>
              <div>{formatDateTime(util.data?.overdueReview.nextRun)}</div>
            </div>
            <div className={p.utilCell}>
              <div className={s.utilLabel}>Alerts created, last run</div>
              <div className="mono">{util.data?.overdueReview.lastRun?.alertsCreated ?? 0}</div>
            </div>
            <div className={p.utilCell}>
              <div className={s.utilLabel}>Latest CSV</div>
              <div>
                {util.data?.exports[0] ? (
                  <a href={`/api/v1/utilities/exports/${util.data.exports[0].name}`} className="mono" style={{ fontSize: 12 }}>
                    {util.data.exports[0].name}
                  </a>
                ) : (
                  '—'
                )}
              </div>
            </div>
            <div className={p.utilCell} style={{ borderBottom: 'none' }}>
              <div className={s.utilLabel}>CoreDataPush heartbeat</div>
              <div>{formatDateTime(util.data?.coreDataPush.lastHeartbeat)}</div>
            </div>
            <div className={p.utilCell} style={{ borderBottom: 'none' }}>
              <div className={s.utilLabel}>Schedule</div>
              <div style={{ fontSize: 12 }}>{util.data?.coreDataPush.schedule}</div>
            </div>
          </div>
        )}
      </Panel>
    </div>
  );
}
