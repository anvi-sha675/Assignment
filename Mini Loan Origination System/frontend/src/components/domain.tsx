import type { ReactNode } from 'react';
import { Check, Minus, X } from 'lucide-react';
import d from './domain.module.css';
import { cx } from './ui';
import { compareDecimal, formatDateTime, percent } from '../lib/format';
import type { ApplicationDetail, HistoryItem, RuleCheck, Status } from '../lib/types';
import { STATUS_LABEL } from '../lib/types';

const STAGES: Array<{ key: Status; label: string }> = [
  { key: 'DRAFT', label: 'Draft' },
  { key: 'UNDER_REVIEW', label: 'Under review' },
  { key: 'APPROVED', label: 'Credit approval' },
  { key: 'DISBURSED', label: 'Disbursed' },
  { key: 'CORE_BANKING_PUSH', label: 'Core banking push' },
  { key: 'EXIT', label: 'Exit' },
];

const REJECTED_AT: Record<string, Status> = { SUBMISSION: 'DRAFT', UNDER_REVIEW: 'UNDER_REVIEW', CREDIT_APPROVAL: 'APPROVED' };

/** Horizontal tracker. A rejected application shows a red branch under the stage where it stopped. */
export function StageTracker({ app }: { app: ApplicationDetail }) {
  const rejected = app.status === 'REJECTED';
  const stopAt = rejected ? REJECTED_AT[app.rejectionStage ?? 'SUBMISSION'] : app.status;
  const currentIndex = STAGES.findIndex((s) => s.key === stopAt);
  const meta: Partial<Record<Status, string | null>> = {
    DRAFT: app.createdAt,
    UNDER_REVIEW: app.submittedAt,
    APPROVED: app.status !== 'UNDER_REVIEW' && app.decidedAt && !(rejected && app.rejectionStage !== 'CREDIT_APPROVAL') ? app.decidedAt : null,
    DISBURSED: app.disbursement?.disbursedAt ?? null,
  };
  return (
    <ol className={d.tracker} aria-label={`Application stage: ${STATUS_LABEL[app.status]}`} style={{ listStyle: 'none', margin: 0 }}>
      {STAGES.map((s, i) => {
        const done = i < currentIndex || (!rejected && app.status === 'EXIT' && i <= currentIndex);
        const current = i === currentIndex;
        const isLast = i === STAGES.length - 1;
        return (
          <li key={s.key} className={d.step} aria-current={current ? 'step' : undefined}>
            {!isLast && <span className={cx(d.stepLine, i < currentIndex && d.stepLineDone)} aria-hidden="true" />}
            <span className={cx(d.node, done && d.nodeDone, current && !rejected && d.nodeCurrent, current && rejected && d.nodeRejected)} aria-hidden="true" />
            <span className={cx(d.stepLabel, (done || current) && d.stepLabelOn)}>{s.label}</span>
            {meta[s.key] && i <= currentIndex && <span className={d.stepMeta}>{formatDateTime(meta[s.key], false)}</span>}
            {current && rejected && <span className={d.branch}>Rejected here</span>}
          </li>
        );
      })}
    </ol>
  );
}

/** Rule-by-rule result with required vs actual values. */
export function RuleChecklist({ checks, pendingLabels }: { checks: RuleCheck[]; pendingLabels?: string[] }) {
  return (
    <ul className={d.rules}>
      {checks.map((c) => (
        <li key={c.ruleCode} className={cx(d.rule, !c.passed && d.ruleFail)}>
          <span className={cx(d.ruleIcon, c.passed ? d.pass : d.fail)} aria-label={c.passed ? 'Pass' : 'Fail'}>
            {c.passed ? <Check /> : <X />}
          </span>
          <div>
            <div className={d.ruleName}>{c.label}</div>
            <div className={d.ruleMsg}>{c.passed ? `Required: ${c.expected}` : c.message}</div>
          </div>
          <div className={d.ruleVals}>
            <div className={d.ruleActual}>{c.actual}</div>
            {!c.passed && <div className={d.ruleMsg}>needs {c.expected}</div>}
          </div>
        </li>
      ))}
      {pendingLabels?.map((l) => (
        <li key={l} className={d.rule}>
          <span className={cx(d.ruleIcon, d.pending)} aria-label="Not evaluated yet">
            <Minus />
          </span>
          <div>
            <div className={d.ruleName}>{l}</div>
            <div className={d.ruleMsg}>Evaluated once a customer is selected</div>
          </div>
          <div />
        </li>
      ))}
    </ul>
  );
}

/** FOIR bar from 0 to 100% with the limit marker (e.g. 50%). Comparison is exact on strings. */
export function FoirGauge({ foir, limit }: { foir: string | null; limit: string }) {
  const over = foir !== null && compareDecimal(foir, limit) > 0;
  const width = foir === null ? 0 : Math.min(100, Math.max(0, Number(foir)));
  const markerLeft = Math.min(100, Number(limit));
  return (
    <div>
      <div className={d.gauge} role="meter" aria-valuemin={0} aria-valuemax={100} aria-valuenow={foir === null ? undefined : width} aria-label={`FOIR ${foir === null ? 'not calculated' : percent(foir)}, limit ${percent(limit)}`}>
        <div className={cx(d.gaugeFill, over && d.gaugeOver)} style={{ width: `${width}%` }} />
        <div className={d.gaugeMarker} style={{ left: `${markerLeft}%` }} />
        <div className={d.gaugeMarkerLabel} style={{ left: `${markerLeft}%` }}>
          limit {percent(limit)}
        </div>
      </div>
    </div>
  );
}

/** Compact table-cell FOIR bar scaled to the product limit: neutral, amber within 15% of the limit, red over it. */
export function FoirMeter({ foir, limit }: { foir: string | null; limit: string | undefined }) {
  if (foir === null || !limit) return <span className={d.meterNone}>{'—'}</span>;
  const max = Number(limit);
  const v = Number(foir);
  const tone = compareDecimal(foir, limit) > 0 ? d.meterBad : v > max * 0.85 ? d.meterWarn : d.meterOk;
  return (
    <span className={d.meter} title={`FOIR ${percent(foir)} against a ${percent(limit)} limit`}>
      <span className={d.meterTrack} aria-hidden="true">
        <span className={cx(d.meterFill, tone)} style={{ width: `${Math.min(100, (v / max) * 100)}%` }} />
      </span>
      <span className={d.meterText}>{v.toFixed(1)}%</span>
    </span>
  );
}

export function ProductTag({ product }: { product: string }) {
  const personal = product === 'PERSONAL';
  return <span className={cx(d.tag, personal ? d.tagPersonal : d.tagEducation)}>{personal ? 'Personal' : product === 'EDUCATION' ? 'Education' : product}</span>;
}

const AVATAR_TONES =['#e9eff5', '#faf3de', '#e6eaef', '#e9f1ec', '#eef0f3'];

/** Initials avatar with name and an optional secondary line (customer code, etc.). */
export function PersonCell({ name, sub, seed }: { name: string; sub?: ReactNode; seed: number }) {
  const initials = name
    .split(/\s+/)
    .slice(0, 2)
    .map((w) => w[0])
    .join('')
    .toUpperCase();
  return (
    <span className={d.person}>
      <span className={d.personAvatar} style={{ background: AVATAR_TONES[seed % AVATAR_TONES.length] }} aria-hidden="true">
        {initials}
      </span>
      <span className={d.personText}>
        <span className={d.personName}>{name}</span>
        {sub && <span className={d.personSub}>{sub}</span>}
      </span>
    </span>
  );
}

export function Metric({ label, children }: { label: string; children: ReactNode }) {
  return (
    <div className={d.metric}>
      <span className={d.metricLabel}>{label}</span>
      <span className={d.metricValue}>{children}</span>
    </div>
  );
}

/** Ageing badge for the review queue: 0-1 neutral, = threshold amber "due today", > threshold red "OVERDUE". */
export function AgeBadge({ days, threshold }: { days: number; threshold: number }) {
  if (days > threshold) return <span className={cx(d.age, d.ageOverdue)}>{days}d OVERDUE</span>;
  if (days === threshold) return <span className={cx(d.age, d.ageDue)}>{days}d due today</span>;
  return <span className={d.age}>{days}d</span>;
}

const ACTION_LABEL: Record<string, string> = {
  CREATE: 'Draft created',
  EDIT: 'Draft edited',
  SUBMIT: 'Submitted for assessment',
  REVIEW_APPROVE: 'Approved by reviewer',
  REVIEW_REJECT: 'Rejected by reviewer',
  CREDIT_APPROVE: 'Credit approval submitted',
  CREDIT_REJECT: 'Rejected at credit approval',
  DISBURSE: 'Disbursed',
  CORE_PUSH_CLAIM: 'Claimed by CoreDataPush',
  CORE_PUSH_COMPLETE: 'Pushed to NG_CORE_BANKING',
};

const STATUS_DOT: Record<Status, string> = {
  DRAFT: 'var(--st-draft)',
  UNDER_REVIEW: 'var(--st-review)',
  APPROVED: 'var(--st-credit)',
  REJECTED: 'var(--st-rejected)',
  DISBURSED: 'var(--st-disbursed)',
  CORE_BANKING_PUSH: 'var(--st-push)',
  EXIT: 'var(--st-exit)',
};

export function HistoryTimeline({ items }: { items: HistoryItem[] }) {
  return (
    <ol className={d.timeline}>
      {items.map((h) => (
        <li key={h.id} className={d.event}>
          <span className={d.eventDot} style={{ background: STATUS_DOT[h.newStatus] }} aria-hidden="true" />
          <div className={d.eventHead}>
            <span className={d.eventAction}>{ACTION_LABEL[h.action] ?? h.action}</span>
            <span className={d.transition}>
              {h.oldStatus ?? '—'} {'→'} {h.newStatus}
            </span>
            <span className={d.eventMeta}>
              by <span className="mono">{h.performedBy}</span> {'·'} {formatDateTime(h.performedAt)}
            </span>
          </div>
          {h.remarks && <div className={d.eventRemarks}>{h.remarks}</div>}
        </li>
      ))}
    </ol>
  );
}
