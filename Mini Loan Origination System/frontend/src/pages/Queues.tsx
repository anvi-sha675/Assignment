import { useState, type ReactNode } from 'react';
import { useNavigate } from 'react-router-dom';
import { useQuery } from '@tanstack/react-query';
import { CheckCircle2, ShieldCheck, Wallet, XCircle } from 'lucide-react';
import p from './pages.module.css';
import { Badge, Button, ButtonLink, DataTable, EmptyState, KeyValue, Money, PageHeader, Panel, Skeleton, StatusPill, ui } from '../components/ui';
import { AgeBadge, FoirMeter, PersonCell, ProductTag, RuleChecklist } from '../components/domain';
import { DecisionModal, DisburseModal, type DecisionKind } from '../components/actions';
import { api, qs } from '../lib/api';
import { useAuth } from '../lib/auth';
import { daysBetween, formatDate, formatDateTime, percent, sumDecimals } from '../lib/format';
import { useDocumentTitle, useMeta } from '../lib/hooks';
import type { ApplicationDetail, ApplicationListItem, Page } from '../lib/types';

function useQueue(status: string, creditApproved?: boolean) {
  return useQuery({
    queryKey: ['queue', status, creditApproved],
    queryFn: () => api.get<Page<ApplicationListItem>>(`/api/v1/applications${qs({ status, creditApproved, sort: 'submittedAt', dir: 'asc', size: 200 })}`),
    refetchInterval: 30_000,
  });
}

function Preview({ id, actions }: { id: number | null; actions: (a: ApplicationDetail) => ReactNode }) {
  const q = useQuery({ queryKey: ['application', String(id)], queryFn: () => api.get<ApplicationDetail>(`/api/v1/applications/${id}`), enabled: id !== null });
  if (id === null) {
    return (
      <Panel title="Preview">
        <EmptyState title="Select an application">Its assessment and actions appear here. Decisions are taken one at a time.</EmptyState>
      </Panel>
    );
  }
  const a = q.data;
  return (
    <Panel title={a ? <span className="mono">{a.applicationNumber}</span> : 'Loading'} sub={a ? `${a.customerName} · ${a.product}` : undefined} actions={a && <ButtonLink to={`/applications/${a.id}`} size="sm">Open</ButtonLink>}>
      {!a ? (
        <Skeleton height={220} />
      ) : (
        <div className={ui.stack}>
          <KeyValue
            items={[
              ['Amount', <Money key="a" value={a.approvedAmount ?? a.requestedAmount} strong />],
              ['Tenure', `${a.tenureMonths} months`],
              ['EMI', <Money key="e" value={a.proposedEmi} />],
              ['FOIR', <span className="mono" key="f">{percent(a.foirPercentage)}</span>],
              ['Submitted by', a.submittedBy],
              ['Reviewer', a.reviewerCode ?? '—'],
            ]}
          />
          <RuleChecklist checks={a.checks} />
          {a.blockedReasons.map((r) => (
            <p key={r} className={ui.small + ' ' + ui.muted}>
              {r}
            </p>
          ))}
          <div className={ui.row}>{actions(a)}</div>
        </div>
      )}
    </Panel>
  );
}

export function ReviewQueuePage() {
  useDocumentTitle('Review queue');
  const meta = useMeta();
  const { hasRole } = useAuth();
  const q = useQueue('UNDER_REVIEW');
  const [selected, setSelected] = useState<number | null>(null);
  const [decision, setDecision] = useState<{ kind: DecisionKind; app: ApplicationListItem | ApplicationDetail } | null>(null);
  const today = meta.data?.businessDate.businessDate;
  const threshold = meta.data?.overdueThresholdDays ?? 2;
  const rows = (q.data?.items ?? [])
    .map((a) => ({ ...a, days: today && a.submittedAt ? daysBetween(a.submittedAt.slice(0, 10), today) : 0 }))
    .sort((x, y) => y.days - x.days);
  return (
    <>
      <PageHeader eyebrow="Decisions" title="Review queue" description={`Applications that passed the automatic checks. Waiting more than ${threshold} calendar days (against the business date) is overdue.`} />
      <div className={p.split}>
        <Panel flush title={`${rows.length} waiting`} sub={rows.length ? `${rows.filter((r) => r.days > threshold).length} overdue · ${rows.filter((r) => r.days === threshold).length} due today` : undefined}>
          <DataTable
            caption="Review queue"
            rows={rows}
            loading={q.isLoading}
            error={q.error}
            onRetry={() => void q.refetch()}
            rowKey={(a) => a.id}
            selectedKey={selected ?? undefined}
            onRowClick={(a) => setSelected(a.id)}
            empty={<EmptyState title="The review queue is empty">Submitted applications that pass eligibility appear here.</EmptyState>}
            columns={[
              { key: 'age', header: 'Waiting', render: (a) => <AgeBadge days={a.days} threshold={threshold} /> },
              { key: 'n', header: 'Application', render: (a) => <span className="mono">{a.applicationNumber}</span> },
              { key: 'c', header: 'Customer', render: (a) => <PersonCell name={a.customerName} sub={a.customerCode} seed={a.customerId} /> },
              { key: 'a', header: 'Amount', align: 'right', render: (a) => <Money value={a.requestedAmount} /> },
              { key: 'f', header: 'FOIR', render: (a) => <FoirMeter foir={a.foirPercentage} limit={meta.data?.products[a.product]?.maxFoirPercent} /> },
              { key: 's', header: 'Submitted', render: (a) => <span className="nowrap" title={formatDateTime(a.submittedAt, false)}>{formatDate(a.submittedAt)}</span> },
            ]}
          />
        </Panel>
        <Preview
          id={selected}
          actions={(a) =>
            hasRole('REVIEWER') &&
            a.allowedActions.includes('APPROVE') && (
              <>
                <Button variant="primary" icon={<CheckCircle2 />} onClick={() => setDecision({ kind: 'APPROVE', app: a })}>Approve</Button>
                <Button variant="danger" icon={<XCircle />} onClick={() => setDecision({ kind: 'REJECT', app: a })}>Reject</Button>
              </>
            )
          }
        />
      </div>
      {decision && <DecisionModal app={decision.app} kind={decision.kind} onClose={() => setDecision(null)} onDone={() => setSelected(null)} />}
    </>
  );
}

export function CreditQueuePage() {
  useDocumentTitle('Credit approval');
  const { hasRole } = useAuth();
  const navigate = useNavigate();
  const q = useQueue('APPROVED', false);
  const [selected, setSelected] = useState<number | null>(null);
  const [decision, setDecision] = useState<{ kind: DecisionKind; app: ApplicationListItem | ApplicationDetail } | null>(null);
  const rows = q.data?.items ?? [];
  return (
    <>
      <PageHeader eyebrow="Decisions" title="Credit approval" description="Reviewer-approved applications. Submitting credit approval generates the Application Form; a credit officer may instead reject with a reason." />
      <div className={p.split}>
        <Panel flush title={`${rows.length} awaiting credit approval`}>
          <DataTable
            caption="Credit approval queue"
            rows={rows}
            loading={q.isLoading}
            error={q.error}
            onRetry={() => void q.refetch()}
            rowKey={(a) => a.id}
            selectedKey={selected ?? undefined}
            onRowClick={(a) => setSelected(a.id)}
            empty={<EmptyState title="Nothing awaits credit approval" />}
            columns={[
              { key: 'n', header: 'Application', render: (a) => <span className="mono">{a.applicationNumber}</span> },
              { key: 'c', header: 'Customer', render: (a) => <PersonCell name={a.customerName} sub={a.customerCode} seed={a.customerId} /> },
              { key: 'p', header: 'Product', render: (a) => <ProductTag product={a.product} /> },
              { key: 'a', header: 'Approved amount', align: 'right', render: (a) => <Money value={a.approvedAmount} /> },
              { key: 'r', header: 'Reviewer', render: (a) => <span className="mono">{a.reviewerCode}</span> },
              { key: 'd', header: 'Approved on', render: (a) => <span className="nowrap">{formatDate(a.decidedAt)}</span> },
            ]}
          />
        </Panel>
        <Preview
          id={selected}
          actions={(a) =>
            hasRole('CREDIT_OFFICER') &&
            a.allowedActions.includes('CREDIT_APPROVE') && (
              <>
                <Button variant="primary" icon={<ShieldCheck />} onClick={() => setDecision({ kind: 'CREDIT_APPROVE', app: a })}>Submit credit approval</Button>
                <Button variant="danger" icon={<XCircle />} onClick={() => setDecision({ kind: 'CREDIT_REJECT', app: a })}>Reject</Button>
              </>
            )
          }
        />
      </div>
      {decision && (
        <DecisionModal
          app={decision.app}
          kind={decision.kind}
          onClose={() => setDecision(null)}
          onDone={(a) => (decision.kind === 'CREDIT_APPROVE' ? navigate(`/applications/${a.id}?tab=documents`) : setSelected(null))}
        />
      )}
    </>
  );
}

export function DisbursementQueuePage() {
  useDocumentTitle('Disbursement');
  const { hasRole } = useAuth();
  const navigate = useNavigate();
  const q = useQueue('APPROVED', true);
  const recent = useQuery({
    queryKey: ['queue', 'recent-disbursed'],
    queryFn: () => api.get<Page<ApplicationListItem>>(`/api/v1/applications${qs({ status: 'DISBURSED,CORE_BANKING_PUSH,EXIT', sort: 'createdAt', dir: 'desc', size: 8 })}`),
  });
  const [target, setTarget] = useState<ApplicationListItem | null>(null);
  const rows = q.data?.items ?? [];
  return (
    <>
      <PageHeader eyebrow="Operations" title="Disbursement" description="Credit-approved loans. The amount is locked to the approved amount and the reference is generated on confirmation." />
      <Panel flush title={`${rows.length} ready to disburse`} sub={rows.length ? <>Total <Money value={sumDecimals(rows.map((r) => r.approvedAmount))} /></> : undefined}>
        <DataTable
          caption="Disbursement queue"
          rows={rows}
          loading={q.isLoading}
          error={q.error}
          onRetry={() => void q.refetch()}
          rowKey={(a) => a.id}
          empty={<EmptyState title="Nothing is ready to disburse">Loans appear here once credit approval is submitted.</EmptyState>}
          columns={[
            { key: 'n', header: 'Application', render: (a) => <span className="mono">{a.applicationNumber}</span> },
            { key: 'c', header: 'Beneficiary', render: (a) => <PersonCell name={a.customerName} sub={a.customerCode} seed={a.customerId} /> },
            { key: 'b', header: 'Branch', render: (a) => <span className="mono">{a.branchCode}</span> },
            { key: 'a', header: 'Amount', align: 'right', render: (a) => <Money value={a.approvedAmount} strong /> },
            { key: 'co', header: 'Credit approved', render: (a) => <span className="nowrap">{a.creditApprovedBy} · {formatDate(a.creditApprovedAt)}</span> },
            {
              key: 'act',
              header: '',
              align: 'right',
              render: (a) =>
                hasRole('DISBURSEMENT_OFFICER') ? (
                  <Button size="sm" variant="primary" icon={<Wallet />} onClick={() => setTarget(a)}>
                    Disburse
                  </Button>
                ) : (
                  <Badge>view only</Badge>
                ),
            },
          ]}
        />
      </Panel>
      <div style={{ height: 16 }} />
      <Panel flush title="Recently disbursed">
        <DataTable
          rows={recent.data?.items}
          loading={recent.isLoading}
          rowKey={(a) => a.id}
          skeletonRows={4}
          onRowClick={(a) => navigate(`/applications/${a.id}?tab=disbursement`)}
          empty={<EmptyState title="No disbursements yet" />}
          columns={[
            { key: 'n', header: 'Application', render: (a) => <span className="mono">{a.applicationNumber}</span> },
            { key: 'c', header: 'Customer', render: (a) => <PersonCell name={a.customerName} sub={a.customerCode} seed={a.customerId} /> },
            { key: 'a', header: 'Amount', align: 'right', render: (a) => <Money value={a.approvedAmount} /> },
            { key: 's', header: 'Status', render: (a) => <StatusPill status={a.status} /> },
          ]}
        />
      </Panel>
      {target && <DisburseModal app={target} onClose={() => setTarget(null)} />}
    </>
  );
}
