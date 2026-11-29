import { useState } from 'react';
import { Link, useParams, useSearchParams } from 'react-router-dom';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { Ban, CheckCircle2, Download, ExternalLink, Pencil, Printer, Send, ShieldCheck, Wallet, XCircle } from 'lucide-react';
import p from './pages.module.css';
import { CalculatorPanel, LoanFields, toRequest, validateLoan, type LoanValues } from './NewApplication';
import { AnchorButton, Badge, Button, ButtonLink, Callout, CopyButton, DataTable, Drawer, EmptyState, ErrorState, KeyValue, Modal, Money, Panel, Skeleton, StatusPill, Tabs, ui, useToast } from '../components/ui';
import { FoirGauge, HistoryTimeline, Metric, RuleChecklist, StageTracker } from '../components/domain';
import { DecisionModal, DisburseModal, type DecisionKind } from '../components/actions';
import { api, ApiError } from '../lib/api';
import { formatDate, formatDateTime, formatIndian, percent, rupees } from '../lib/format';
import { useDocumentTitle, useMeta } from '../lib/hooks';
import type { ApplicationDetail, CoreBankingRecord, HistoryItem, Product, SystemAlert } from '../lib/types';

type TabKey = 'overview' | 'assessment' | 'schedule' | 'history' | 'documents' | 'disbursement' | 'core';

interface Schedule {
  emi: string;
  rows: Array<{ month: number; opening: string; emi: string; interest: string; principal: string; closing: string }>;
  totalInterest: string;
  totalPayable: string;
}

export function ApplicationDetailPage() {
  const { id } = useParams();
  const [params, setParams] = useSearchParams();
  const tab = (params.get('tab') as TabKey) || 'overview';
  const setTab = (t: TabKey) => setParams((prev) => { const n = new URLSearchParams(prev); n.set('tab', t); return n; }, { replace: true });
  const q = useQuery({ queryKey: ['application', id], queryFn: () => api.get<ApplicationDetail>(`/api/v1/applications/${id}`) });
  const history = useQuery({ queryKey: ['application', id, 'history'], queryFn: () => api.get<HistoryItem[]>(`/api/v1/applications/${id}/history`) });
  const [decision, setDecision] = useState<DecisionKind | null>(null);
  const [disburse, setDisburse] = useState(false);
  const [editing, setEditing] = useState(false);
  const [submitting, setSubmitting] = useState(false);
  useDocumentTitle(q.data?.applicationNumber ?? 'Application');

  if (q.error) return <ErrorState error={q.error} onRetry={() => void q.refetch()} />;
  const a = q.data;
  if (!a) {
    return (
      <div className={ui.stack}>
        <Skeleton height={140} />
        <Skeleton height={320} />
      </div>
    );
  }
  const can = (x: string) => a.allowedActions.includes(x);
  const listLike = { id: a.id, applicationNumber: a.applicationNumber, customerName: a.customerName, requestedAmount: a.requestedAmount, approvedAmount: a.approvedAmount, branchCode: a.branchCode, product: a.product };

  return (
    <>
      <div className={p.appHead}>
        <div className={p.appTitle}>
          <span className={p.appNumber}>{a.applicationNumber}</span>
          <CopyButton text={a.applicationNumber} label="application number" />
          <StatusPill status={a.status} />
          {a.status === 'APPROVED' && (a.creditApprovedAt ? <Badge tone="ok">credit approved</Badge> : <Badge tone="warn">credit approval pending</Badge>)}
        </div>
        <div className={p.appMeta}>
          <span>
            Customer <Link to={`/customers/${a.customerId}`}><strong>{a.customerName}</strong></Link> <span className="mono">{a.customerCode}</span>
          </span>
          <span>
            Product <strong>{a.product === 'PERSONAL' ? 'Personal' : 'Education'}</strong>
          </span>
          <span>
            Branch <strong>{a.branchCode}</strong> {a.branchName}
          </span>
          <span>
            Amount <strong><Money value={a.approvedAmount ?? a.requestedAmount} /></strong> over <strong>{a.tenureMonths} months</strong>
          </span>
        </div>
        <StageTracker app={a} />
        {(a.allowedActions.length > 0 || a.blockedReasons.length > 0) && (
          <div className={`${p.actionBar} no-print`}>
            {can('EDIT') && <Button icon={<Pencil />} onClick={() => setEditing(true)}>Edit draft</Button>}
            {can('SUBMIT') && <Button variant="primary" icon={<Send />} onClick={() => setSubmitting(true)}>Submit</Button>}
            {can('APPROVE') && <Button variant="primary" icon={<CheckCircle2 />} onClick={() => setDecision('APPROVE')}>Approve</Button>}
            {can('REJECT') && <Button variant="danger" icon={<XCircle />} onClick={() => setDecision('REJECT')}>Reject</Button>}
            {can('CREDIT_APPROVE') && <Button variant="primary" icon={<ShieldCheck />} onClick={() => setDecision('CREDIT_APPROVE')}>Submit credit approval</Button>}
            {can('CREDIT_REJECT') && <Button variant="danger" icon={<Ban />} onClick={() => setDecision('CREDIT_REJECT')}>Reject at credit</Button>}
            {can('DISBURSE') && <Button variant="primary" icon={<Wallet />} onClick={() => setDisburse(true)}>Disburse</Button>}
            {a.blockedReasons.map((r) => (
              <span key={r} className={ui.muted} style={{ fontSize: 12 }}>
                {r}
              </span>
            ))}
          </div>
        )}
      </div>

      {a.status === 'REJECTED' && (
        <div className={p.rejectPanel} role="region" aria-label="Rejection reasons">
          <h3>
            Rejected at {a.rejectionStage === 'SUBMISSION' ? 'submission (eligibility)' : a.rejectionStage === 'UNDER_REVIEW' ? 'review' : 'credit approval'} on {formatDateTime(a.decidedAt)}
          </h3>
          {a.violations.length > 0 && (
            <ul style={{ margin: 0, paddingLeft: 18 }}>
              {a.violations.map((v) => (
                <li key={v.ruleCode} style={{ marginBottom: 4 }}>
                  <strong>{v.ruleCode.replaceAll('_', ' ').toLowerCase()}</strong>: {v.message}{' '}
                  <span className={ui.muted}>
                    (required {v.expected}; actual <span className="mono">{v.actual}</span>)
                  </span>
                </li>
              ))}
            </ul>
          )}
          {a.rejectionStage === 'UNDER_REVIEW' && a.decisionReason && (
            <p>
              Reviewer <span className="mono">{a.reviewerCode}</span>: {a.decisionReason}
            </p>
          )}
          {a.rejectionStage === 'CREDIT_APPROVAL' && a.creditDecisionReason && <p>Credit officer: {a.creditDecisionReason}</p>}
        </div>
      )}

      <Tabs<TabKey>
        active={tab}
        onChange={setTab}
        tabs={[
          { key: 'overview', label: 'Overview' },
          { key: 'assessment', label: 'Assessment' },
          { key: 'schedule', label: 'Repayment schedule' },
          { key: 'history', label: 'History', count: history.data?.length },
          { key: 'documents', label: 'Documents' },
          { key: 'disbursement', label: 'Disbursement' },
          { key: 'core', label: 'Core banking' },
        ]}
      />
      {tab === 'overview' && <Overview a={a} />}
      {tab === 'assessment' && <Assessment a={a} />}
      {tab === 'schedule' && <RepaymentSchedule a={a} />}
      {tab === 'history' && (
        <Panel title="Audit timeline" sub="Every state change, with who, when (business time) and why">
          {history.isLoading ? <Skeleton height={160} /> : history.error ? <ErrorState error={history.error} /> : <HistoryTimeline items={history.data ?? []} />}
        </Panel>
      )}
      {tab === 'documents' && <Documents a={a} />}
      {tab === 'disbursement' && <DisbursementTab a={a} />}
      {tab === 'core' && <CoreTab a={a} />}

      {decision && <DecisionModal app={listLike} kind={decision} onClose={() => setDecision(null)} onDone={(x) => x.status === 'APPROVED' && decision === 'CREDIT_APPROVE' && setTab('documents')} />}
      {disburse && <DisburseModal app={listLike} onClose={() => setDisburse(false)} />}
      {editing && <EditDraft a={a} onClose={() => setEditing(false)} />}
      {submitting && <SubmitModal a={a} onClose={() => setSubmitting(false)} />}
    </>
  );
}

function Overview({ a }: { a: ApplicationDetail }) {
  return (
    <div className={p.twoCol}>
      <Panel title="Loan request" flush>
        <KeyValue
          items={[
            ['Requested amount', <Money key="r" value={a.requestedAmount} />],
            ['Tenure', `${a.tenureMonths} months`],
            ['Monthly net income', <Money key="i" value={a.monthlyIncome} />],
            ['Existing obligations', <Money key="o" value={a.existingMonthlyObligations} />],
            ['Co-borrower', a.coBorrowerName ? `${a.coBorrowerName} (${a.coBorrowerRelation?.toLowerCase()})` : 'None'],
            ['Approved amount', <Money key="a" value={a.approvedAmount} />],
          ]}
        />
      </Panel>
      <Panel title="Decisions" flush>
        <KeyValue
          items={[
            ['Created', `${formatDateTime(a.createdAt)} by ${a.createdBy}`],
            ['Submitted', a.submittedAt ? `${formatDateTime(a.submittedAt)} by ${a.submittedBy}` : 'Not yet'],
            ['Review', a.reviewerCode ? `${a.reviewerCode}, ${formatDateTime(a.decidedAt)}` : '—'],
            ['Reviewer remarks', a.decisionReason ?? '—'],
            ['Credit approval', a.creditApprovedBy ? `${a.creditApprovedBy}, ${formatDateTime(a.creditApprovedAt)}` : '—'],
            ['Disbursement', a.disbursement ? <span className="mono" key="d">{a.disbursement.reference}</span> : '—'],
          ]}
        />
      </Panel>
    </div>
  );
}

function Assessment({ a }: { a: ApplicationDetail }) {
  const meta = useMeta();
  const [showSnapshot, setShowSnapshot] = useState(false);
  if (!a.submittedAt) {
    return (
      <div className={p.twoCol}>
        <Panel title="Not assessed yet">
          <p className={ui.muted}>The assessment is computed and frozen at submission. Until then, this live preview uses the current rules.</p>
        </Panel>
        <CalculatorPanel
          product={a.product as Product}
          customerId={a.customerId}
          rules={meta.data?.products[a.product]}
          values={{ branchCode: a.branchCode, requestedAmount: a.requestedAmount, tenureMonths: String(a.tenureMonths), monthlyIncome: a.monthlyIncome, existingMonthlyObligations: a.existingMonthlyObligations, hasCoBorrower: !!a.coBorrowerName, coBorrowerName: a.coBorrowerName ?? '', coBorrowerRelation: a.coBorrowerRelation ?? '' }}
        />
      </div>
    );
  }
  const snapshot = a.ruleSnapshot ? (JSON.parse(a.ruleSnapshot) as { rules: { versionNo: number; maxFoirPercent: string }; businessDate: string; result: { foirPercentFullPrecision: string } }) : null;
  return (
    <div className={p.twoCol}>
      <Panel title="Result at submission" sub={snapshot ? `Business date ${formatDate(snapshot.businessDate)} · rules v${snapshot.rules.versionNo}` : undefined}>
        <div className={p.metrics}>
          <Metric label="Interest rate">{formatIndian(a.annualInterestRate, 2)}% p.a.</Metric>
          <Metric label="Monthly EMI">{rupees(a.proposedEmi)}</Metric>
          <Metric label="FOIR">{percent(a.foirPercentage)}</Metric>
          <Metric label="Eligible">{a.eligible ? 'Yes' : 'No'}</Metric>
        </div>
        <FoirGauge foir={snapshot?.result.foirPercentFullPrecision ?? a.foirPercentage} limit={snapshot?.rules.maxFoirPercent ?? '50'} />
        {snapshot && (
          <p className={ui.small + ' ' + ui.muted}>
            FOIR compared at full precision: <span className="mono">{snapshot.result.foirPercentFullPrecision}%</span>
          </p>
        )}
        <div style={{ marginTop: 12 }}>
          <Button size="sm" onClick={() => setShowSnapshot((s) => !s)}>
            {showSnapshot ? 'Hide' : 'Show'} rule snapshot (JSON)
          </Button>
        </div>
        {showSnapshot && a.ruleSnapshot && (
          <pre className={p.sql} style={{ marginTop: 12, whiteSpace: 'pre-wrap' }}>
            {JSON.stringify(JSON.parse(a.ruleSnapshot), null, 2)}
          </pre>
        )}
      </Panel>
      <Panel title="Each rule" sub="Required vs actual values, as evaluated at submission">
        <RuleChecklist checks={a.checks} />
      </Panel>
    </div>
  );
}

function RepaymentSchedule({ a }: { a: ApplicationDetail }) {
  const q = useQuery({ queryKey: ['schedule', a.id], queryFn: () => api.get<Schedule>(`/api/v1/applications/${a.id}/schedule`) });
  return (
    <Panel
      title="Amortization schedule"
      sub="Display only; not part of eligibility. Monthly interest rounded to paise; the last instalment clears the residue."
      actions={q.data && (
        <span style={{ fontSize: 13 }}>
          Total interest <Money value={q.data.totalInterest} strong /> {'·'} Total payable <Money value={q.data.totalPayable} strong />
        </span>
      )}
      flush
    >
      <DataTable
        rows={q.data?.rows}
        loading={q.isLoading}
        error={q.error}
        rowKey={(r) => r.month}
        columns={[
          { key: 'm', header: 'Month', align: 'right', render: (r) => <span className="mono">{r.month}</span> },
          { key: 'o', header: 'Opening', align: 'right', render: (r) => <Money value={r.opening} /> },
          { key: 'e', header: 'EMI', align: 'right', render: (r) => <Money value={r.emi} /> },
          { key: 'i', header: 'Interest', align: 'right', render: (r) => <Money value={r.interest} />, footer: q.data && <Money value={q.data.totalInterest} strong /> },
          { key: 'p', header: 'Principal', align: 'right', render: (r) => <Money value={r.principal} /> },
          { key: 'c', header: 'Closing', align: 'right', render: (r) => <Money value={r.closing} /> },
        ]}
      />
    </Panel>
  );
}

function Documents({ a }: { a: ApplicationDetail }) {
  const docs = useQuery({ queryKey: ['documents', a.id], queryFn: () => api.get<Array<{ id: number; type: string; fileName: string; sizeBytes?: number; createdAt: string; createdBy: string; url: string }>>(`/api/v1/applications/${a.id}/documents`) });
  const [preview, setPreview] = useState(a.hasApplicationForm);
  return (
    <div className={ui.stack}>
      <Panel title="Documents" flush>
        <DataTable
          rows={docs.data}
          loading={docs.isLoading}
          error={docs.error}
          rowKey={(d) => d.type + d.id}
          empty={<EmptyState title="No documents yet">The Application Form is generated when credit approval is submitted; the receipt after disbursement.</EmptyState>}
          columns={[
            { key: 't', header: 'Document', render: (d) => (d.type === 'APPLICATION_FORM' ? 'Application Form' : 'Disbursement receipt') },
            { key: 'f', header: 'File', render: (d) => <span className="mono" style={{ fontSize: 12 }}>{d.fileName}</span> },
            { key: 'c', header: 'Created', render: (d) => `${formatDateTime(d.createdAt)} by ${d.createdBy}` },
            {
              key: 'a',
              header: '',
              align: 'right',
              render: (d) => (
                <span className={ui.row} style={{ justifyContent: 'flex-end' }}>
                  <AnchorButton href={d.url} newTab size="sm" variant="ghost" icon={<ExternalLink />}>Open</AnchorButton>
                  <AnchorButton href={`${d.url}?download=true`} size="sm" variant="ghost" icon={<Download />}>Download</AnchorButton>
                  {d.type === 'APPLICATION_FORM' ? (
                    <ButtonLink to={`/applications/${a.id}/form/print`} size="sm" variant="ghost" icon={<Printer />}>Print view</ButtonLink>
                  ) : (
                    <ButtonLink to={`/applications/${a.id}/receipt`} size="sm" variant="ghost" icon={<Printer />}>Receipt</ButtonLink>
                  )}
                </span>
              ),
            },
          ]}
        />
      </Panel>
      {a.hasApplicationForm && (
        <Panel title="Application Form preview" actions={<Button size="sm" onClick={() => setPreview((v) => !v)}>{preview ? 'Hide' : 'Show'}</Button>}>
          {preview && <iframe title="Application Form PDF" className={p.pdfFrame} src={`/api/v1/applications/${a.id}/form.pdf`} />}
        </Panel>
      )}
    </div>
  );
}

function DisbursementTab({ a }: { a: ApplicationDetail }) {
  if (!a.disbursement) {
    return (
      <Panel title="Disbursement">
        <EmptyState title="Not disbursed">
          {a.status === 'APPROVED' && a.creditApprovedAt ? 'Credit approval is complete; a disbursement officer can disburse from the Disbursement queue.' : 'Disbursement becomes possible after credit approval.'}
        </EmptyState>
      </Panel>
    );
  }
  const d = a.disbursement;
  return (
    <Panel title="Disbursement" sub="Simulated; recorded once and never changed manually" actions={<ButtonLink to={`/applications/${a.id}/receipt`} size="sm" icon={<Printer />}>Receipt</ButtonLink>} flush>
      <KeyValue
        items={[
          ['Reference', <span className="mono" key="r">{d.reference} <CopyButton text={d.reference} label="reference" /></span>],
          ['Amount', <Money key="a" value={d.amount} strong />],
          ['Date and time', formatDateTime(d.disbursedAt)],
          ['Disbursed by', <span className="mono" key="b">{d.disbursedBy}</span>],
          ['Branch', d.branchCode],
          ['Approved amount', <Money key="ap" value={a.approvedAmount} />],
        ]}
      />
    </Panel>
  );
}

function CoreTab({ a }: { a: ApplicationDetail }) {
  const core = useQuery({ queryKey: ['core', a.id], queryFn: () => api.get<CoreBankingRecord | undefined>(`/api/v1/applications/${a.id}/core-banking`) });
  const alerts = useQuery({ queryKey: ['alerts', a.id], queryFn: () => api.get<SystemAlert[]>(`/api/v1/applications/${a.id}/alerts`) });
  const r = core.data;
  return (
    <div className={ui.stack}>
      {a.corePushAttempts > 0 && a.status !== 'EXIT' && (
        <Callout tone="bad" title={`Core push failed ${a.corePushAttempts} time(s); retried automatically with backoff`}>
          <span className="mono" style={{ fontSize: 12 }}>{a.corePushLastError}</span>
        </Callout>
      )}
      <Panel title="NG_CORE_BANKING record" sub="Pushed by the CoreDataPush utility; KYC details masked" flush>
        {core.isLoading ? (
          <div style={{ padding: 16 }}>
            <Skeleton height={120} />
          </div>
        ) : r ? (
          <KeyValue
            items={[
              ['Core ID', <span className="mono" key="c">{r.coreId}</span>],
              ['Pushed at', formatDateTime(r.pushedAt)],
              ['Customer', `${r.customerName} (${r.customerCode})`],
              ['Date of birth', formatDate(r.dateOfBirth)],
              ['Address', r.address],
              ['KYC', <span className="mono" key="k">{r.kycDetails}</span>],
              ['Approved amount', <Money key="a" value={r.approvedAmount} />],
              ['Disbursed amount', <Money key="d" value={r.disbursedAmount} />],
              ['Disbursed date', formatDate(r.disbursedDate)],
              ['Reference', <span className="mono" key="r">{r.disbursementReference}</span>],
            ]}
          />
        ) : (
          <EmptyState title="Not in core banking yet">{a.status === 'DISBURSED' || a.status === 'CORE_BANKING_PUSH' ? 'The CoreDataPush utility picks this up on its next cycle.' : 'Only disbursed applications are pushed.'}</EmptyState>
        )}
      </Panel>
      {(alerts.data?.length ?? 0) > 0 && (
        <Panel title="Alerts" flush>
          <DataTable
            rows={alerts.data}
            rowKey={(x) => x.alertId}
            columns={[
              { key: 't', header: 'Type', render: (x) => <Badge tone="warn">{x.alertType}</Badge> },
              { key: 'd', header: 'Date', render: (x) => formatDate(x.alertDate) },
              { key: 'x', header: 'Details', render: (x) => x.details },
            ]}
          />
        </Panel>
      )}
    </div>
  );
}

function EditDraft({ a, onClose }: { a: ApplicationDetail; onClose: () => void }) {
  const meta = useMeta();
  const qc = useQueryClient();
  const toast = useToast();
  const [values, setValues] = useState<LoanValues>({ branchCode: a.branchCode, requestedAmount: a.requestedAmount, tenureMonths: String(a.tenureMonths), monthlyIncome: a.monthlyIncome, existingMonthlyObligations: a.existingMonthlyObligations, hasCoBorrower: !!a.coBorrowerName, coBorrowerName: a.coBorrowerName ?? '', coBorrowerRelation: a.coBorrowerRelation ?? '' });
  const [errors, setErrors] = useState<Record<string, string>>({});
  const [error, setError] = useState<string | null>(null);
  const m = useMutation({
    mutationFn: () => api.put<ApplicationDetail>(`/api/v1/applications/${a.id}`, toRequest(a.customerId, a.product, values, a.version)),
    onSuccess: () => {
      void qc.invalidateQueries({ queryKey: ['application', String(a.id)] });
      toast('Draft saved');
      onClose();
    },
    onError: (e) => {
      if (e instanceof ApiError) {
        setErrors(e.fieldMap());
        setError(e.message);
      }
    },
  });
  return (
    <Drawer
      title={`Edit ${a.applicationNumber}`}
      onClose={onClose}
      footer={
        <>
          <Button onClick={onClose}>Cancel</Button>
          <Button
            variant="primary"
            busy={m.isPending}
            onClick={() => {
              const e = validateLoan(values);
              setErrors(e);
              if (!Object.keys(e).length) m.mutate();
            }}
          >
            Save draft
          </Button>
        </>
      }
    >
      <div className={ui.stack}>
        {error && <Callout tone="bad">{error}</Callout>}
        <LoanFields rules={meta.data?.products[a.product]} values={values} onChange={setValues} errors={errors} branches={meta.data?.branches ?? []} />
        <CalculatorPanel product={a.product} values={values} customerId={a.customerId} rules={meta.data?.products[a.product]} />
      </div>
    </Drawer>
  );
}

function SubmitModal({ a, onClose }: { a: ApplicationDetail; onClose: () => void }) {
  const qc = useQueryClient();
  const toast = useToast();
  const [error, setError] = useState<string | null>(null);
  const m = useMutation({
    mutationFn: () => api.post<{ application: ApplicationDetail; eligible: boolean }>(`/api/v1/applications/${a.id}/submit`),
    onSuccess: (r) => {
      void qc.invalidateQueries();
      toast(r.eligible ? `${a.applicationNumber} is eligible and now Under Review` : `${a.applicationNumber} was rejected: see the failed rules`, r.eligible ? 'ok' : 'bad');
      onClose();
    },
    onError: (e) => setError(e instanceof Error ? e.message : 'Failed'),
  });
  return (
    <Modal
      title="Submit for assessment?"
      onClose={onClose}
      footer={
        <>
          <Button onClick={onClose}>Cancel</Button>
          <Button variant="primary" busy={m.isPending} onClick={() => m.mutate()} data-autofocus>
            Submit
          </Button>
        </>
      }
    >
      <p>Every lending rule is evaluated against the business date and the current product rules, which are snapshotted onto the application. After submission the application can no longer be edited.</p>
      {error && <Callout tone="bad">{error}</Callout>}
    </Modal>
  );
}
