import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { useNavigate } from 'react-router-dom';
import { RefreshCw } from 'lucide-react';
import p from './pages.module.css';
import { Button, Callout, DataTable, EmptyState, ErrorState, Money, PageHeader, Pagination, Panel, Skeleton, cx, useToast } from '../components/ui';
import { PersonCell } from '../components/domain';
import { api, qs } from '../lib/api';
import { useAuth } from '../lib/auth';
import { formatDate, formatDateTime } from '../lib/format';
import { useDocumentTitle, useUrlFilters } from '../lib/hooks';
import type { CoreBankingRecord, Page, Reconciliation } from '../lib/types';

export function CoreBankingPage() {
  useDocumentTitle('Core banking');
  const { hasRole } = useAuth();
  const navigate = useNavigate();
  const qc = useQueryClient();
  const toast = useToast();
  const [f, setF] = useUrlFilters(['page'] as const);
  const page = Number(f.page || 0);
  const recon = useQuery({ queryKey: ['reconciliation'], queryFn: () => api.get<{ report: Reconciliation; healthy: boolean }>('/api/v1/core-banking/reconciliation'), refetchInterval: 15_000 });
  const rows = useQuery({ queryKey: ['core-banking', page], queryFn: () => api.get<Page<CoreBankingRecord>>(`/api/v1/core-banking${qs({ page, size: 20 })}`), refetchInterval: 15_000 });
  const run = useMutation({
    mutationFn: () => api.post<{ claimed: number; pushed: number; recovered: number; failed: number }>('/api/v1/utilities/core-push/run'),
    onSuccess: (r) => {
      toast(`CoreDataPush: pushed ${r.pushed}, recovered ${r.recovered}, failed ${r.failed}`, r.failed ? 'bad' : 'ok');
      void qc.invalidateQueries();
    },
    onError: (e) => toast((e as Error).message, 'bad'),
  });
  const r = recon.data?.report;
  const cells: Array<{ label: string; value: number | undefined; good?: boolean; hint: string }> = [
    { label: 'Disbursed or later', value: r?.disbursedOrLater, hint: 'DISBURSED, CORE_BANKING_PUSH, EXIT' },
    { label: 'Pushed to core', value: r?.coreRows, hint: 'rows in NG_CORE_BANKING' },
    { label: 'In flight', value: r?.pendingPush, hint: 'waiting for the next cycle' },
    { label: 'Missing', value: r?.missing, good: r ? r.missing === 0 : undefined, hint: 'EXIT without a core row; must be 0' },
    { label: 'Duplicates', value: r?.duplicates, good: r ? r.duplicates === 0 : undefined, hint: 'blocked by UNIQUE(application_id)' },
    { label: 'Amount mismatches', value: r?.amountMismatches, good: r ? r.amountMismatches === 0 : undefined, hint: 'approved vs disbursed vs core' },
  ];
  return (
    <>
      <PageHeader
        eyebrow="Operations"
        title="Core banking"
        description="NG_CORE_BANKING receives every disbursed loan through the two-phase CoreDataPush utility. The reconciliation proves nothing is missed or duplicated."
        actions={hasRole('ADMIN') && <Button icon={<RefreshCw />} onClick={() => run.mutate()} busy={run.isPending}>Run CoreDataPush now</Button>}
      />
      <Panel title="Reconciliation" sub={r ? <>Disbursed <Money value={r.disbursedTotal} /> {'·'} in core <Money value={r.coreTotal} /></> : undefined} flush>
        {recon.error ? (
          <div style={{ padding: 12 }}>
            <ErrorState error={recon.error} onRetry={() => void recon.refetch()} />
          </div>
        ) : (
          <div className={p.recon}>
            {cells.map((c) => (
              <div key={c.label} className={p.reconCell}>
                <div style={{ fontSize: 12, color: 'var(--muted)' }}>{c.label}</div>
                <div className={cx(p.reconValue, c.good === true && p.reconOk, c.good === false && p.reconBad)}>{c.value ?? <Skeleton width={40} height={26} />}</div>
                <div style={{ fontSize: 11.5, color: 'var(--muted)' }}>{c.hint}</div>
              </div>
            ))}
          </div>
        )}
      </Panel>
      {r && (r.stuck.length > 0 || r.missingItems.some((m) => m.status === 'EXIT') || r.mismatchItems.length > 0) && (
        <div style={{ marginTop: 16 }}>
          <Callout tone="bad" title="Needs attention">
            {r.stuck.map((s) => (
              <div key={s.applicationId}>
                <a href={`/applications/${s.applicationId}?tab=core`} className="mono">{s.applicationNumber}</a> {s.status}, {s.attempts} attempt(s), next try {formatDateTime(s.nextAttemptAt)}: <span className="mono" style={{ fontSize: 12 }}>{s.lastError}</span>
              </div>
            ))}
            {r.mismatchItems.map((m) => (
              <div key={m.applicationId}>
                <span className="mono">{m.applicationNumber}</span>: approved <Money value={m.approvedAmount} />, disbursed <Money value={m.disbursedAmount} />, core <Money value={m.coreDisbursed} />
              </div>
            ))}
          </Callout>
        </div>
      )}
      {r && recon.data?.healthy && r.stuck.length === 0 && (
        <div style={{ marginTop: 16 }}>
          <Callout tone="ok">Reconciled: every exited loan has exactly one core record and all amounts agree.</Callout>
        </div>
      )}
      <div style={{ height: 16 }} />
      <Panel title="NG_CORE_BANKING" sub="KYC details are stored masked" flush>
        <div className={p.oneLine}>
        <DataTable
          caption="Core banking records"
          rows={rows.data?.items}
          loading={rows.isLoading}
          error={rows.error}
          rowKey={(x) => x.coreId}
          onRowClick={(x) => navigate(`/applications/${x.applicationId}?tab=core`)}
          empty={<EmptyState title="No records pushed yet">Disbursed loans arrive here within one CoreDataPush cycle.</EmptyState>}
          columns={[
            { key: 'id', header: 'Core ID', align: 'right', render: (x) => <span className="mono">{x.coreId}</span> },
            { key: 'app', header: 'Application', render: (x) => <span className="mono">{x.applicationNumber}</span> },
            { key: 'cust', header: 'Customer', render: (x) => <PersonCell name={x.customerName} sub={x.customerCode} seed={x.customerId} /> },
            {
              key: 'kyc',
              header: 'KYC',
              render: (x) => (
                <span className="mono" style={{ display: 'flex', flexDirection: 'column', fontSize: 12, lineHeight: 1.4 }}>
                  {x.kycDetails.split('|').map((part) => (
                    <span key={part}>{part.trim()}</span>
                  ))}
                </span>
              ),
            },
            { key: 'ap', header: 'Approved', align: 'right', render: (x) => <Money value={x.approvedAmount} /> },
            { key: 'di', header: 'Disbursed', align: 'right', render: (x) => <Money value={x.disbursedAmount} /> },
            { key: 'dd', header: 'Disbursed on', render: (x) => formatDate(x.disbursedDate) },
            { key: 'ref', header: 'Reference', render: (x) => <span className="mono" style={{ fontSize: 12 }}>{x.disbursementReference}</span> },
            { key: 'p', header: 'Pushed at', render: (x) => formatDateTime(x.pushedAt, false) },
          ]}
        />
        </div>
        {rows.data && <Pagination page={page} size={20} total={rows.data.total} totalPages={rows.data.totalPages} onPage={(pg) => setF({ page: pg }, false)} />}
      </Panel>
    </>
  );
}
