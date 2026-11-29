import { useState } from 'react';
import { useSearchParams } from 'react-router-dom';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { Play } from 'lucide-react';
import p from './pages.module.css';
import { Badge, Button, Callout, DataTable, EmptyState, Field, KeyValue, PageHeader, Panel, Tabs, TextInput, ui, useToast } from '../components/ui';
import { TimeInput } from '../components/DateInput';
import { api, ApiError } from '../lib/api';
import { useAuth } from '../lib/auth';
import { formatDate, formatDateTime } from '../lib/format';
import { useDocumentTitle } from '../lib/hooks';
import type { SystemAlert, UtilityRun } from '../lib/types';

interface Status {
  schedule: string;
  nextRun: string | null;
  lastRun: UtilityRun | null;
  recentRuns: UtilityRun[];
  lastHeartbeat: string | null;
  scheduled: boolean;
}
interface UtilityStatus {
  overdueReview: Status;
  coreDataPush: Status;
  corePushHealthy: boolean;
  exports: Array<{ name: string; sizeBytes: number; modifiedAt: string }>;
}

const RESULT_TONE: Record<string, 'ok' | 'warn' | 'bad' | undefined> = { SUCCESS: 'ok', PARTIAL: 'warn', SKIPPED: undefined, FAILED: 'bad', RUNNING: 'warn' };

export function UtilitiesPage() {
  useDocumentTitle('Utilities');
  const { hasRole } = useAuth();
  const qc = useQueryClient();
  const toast = useToast();
  const [params] = useSearchParams();
  const [tab, setTab] = useState<'runs' | 'alerts' | 'exports'>(() => {
    const t = params.get('tab');
    return t === 'alerts' || t === 'exports' ? t : 'runs';
  });
  const status = useQuery({ queryKey: ['utilities-status'], queryFn: () => api.get<UtilityStatus>('/api/v1/utilities/status'), refetchInterval: 10_000 });
  const runs = useQuery({ queryKey: ['utility-runs'], queryFn: () => api.get<UtilityRun[]>('/api/v1/utilities/runs'), refetchInterval: 15_000 });
  const alerts = useQuery({ queryKey: ['alerts'], queryFn: () => api.get<SystemAlert[]>('/api/v1/alerts') });
  const schedule = useQuery({ queryKey: ['schedule'], queryFn: () => api.get<{ overdueRunTime: string; overdueThresholdDays: number; corePushIntervalSeconds: number }>('/api/v1/admin/schedule') });
  const runOverdue = useMutation({
    mutationFn: () => api.post<UtilityRun>('/api/v1/utilities/overdue/run'),
    onSuccess: (r) => {
      toast(`Overdue Review ${r.result.toLowerCase()}: ${r.applicationsProcessed} pending, ${r.alertsCreated} new alert(s)`, r.result === 'SUCCESS' ? 'ok' : 'bad');
      void qc.invalidateQueries();
    },
    onError: (e) => toast((e as Error).message, 'bad'),
  });
  const runPush = useMutation({
    mutationFn: () => api.post<{ claimed: number; pushed: number; recovered: number; failed: number }>('/api/v1/utilities/core-push/run'),
    onSuccess: (r) => {
      toast(`CoreDataPush: claimed ${r.claimed}, pushed ${r.pushed}, recovered ${r.recovered}, failed ${r.failed}`, r.failed ? 'bad' : 'ok');
      void qc.invalidateQueries();
    },
    onError: (e) => toast((e as Error).message, 'bad'),
  });
  const s = status.data;
  const ack = useMutation({
    mutationFn: (id: number) => api.post(`/api/v1/alerts/${id}/ack`),
    onSuccess: () => void qc.invalidateQueries({ queryKey: ['alerts'] }),
    onError: (e) => toast((e as Error).message, 'bad'),
  });
  return (
    <>
      <PageHeader eyebrow="Operations" title="Background utilities" description="Both utilities run on a java.util.concurrent.ScheduledExecutorService. Run Now calls exactly the same method as the schedule." />
      <div className={p.utilGrid}>
        <Panel
          title="Overdue Review"
          sub={s?.overdueReview.schedule}
          actions={hasRole('ADMIN') && <Button variant="primary" icon={<Play />} busy={runOverdue.isPending} onClick={() => runOverdue.mutate()}>Run utility now</Button>}
          flush
        >
          <KeyValue
            items={[
              ['Next scheduled run', formatDateTime(s?.overdueReview.nextRun)],
              ['Last run', s?.overdueReview.lastRun ? `${formatDateTime(s.overdueReview.lastRun.startedAt)} (${s.overdueReview.lastRun.triggerType.toLowerCase()})` : 'Never'],
              ['Last result', s?.overdueReview.lastRun ? <Badge key="r" tone={RESULT_TONE[s.overdueReview.lastRun.result]}>{s.overdueReview.lastRun.result}</Badge> : '—'],
              ['Pending / new alerts', s?.overdueReview.lastRun ? `${s.overdueReview.lastRun.applicationsProcessed} / ${s.overdueReview.lastRun.alertsCreated}` : '—'],
            ]}
          />
          <p className={ui.small + ' ' + ui.muted} style={{ padding: '10px 16px' }}>
            Flags UNDER_REVIEW applications waiting more than {schedule.data?.overdueThresholdDays ?? 2} calendar days (business date), raises one REVIEW_OVERDUE alert per application, and exports all pending reviews to CSV. It never changes a status.
          </p>
        </Panel>
        <Panel
          title="CoreDataPush"
          sub={s?.coreDataPush.schedule}
          actions={hasRole('ADMIN') && <Button variant="primary" icon={<Play />} busy={runPush.isPending} onClick={() => runPush.mutate()}>Run now</Button>}
          flush
        >
          <KeyValue
            items={[
              ['Heartbeat (last cycle)', formatDateTime(s?.coreDataPush.lastHeartbeat)],
              ['Health', s ? <Badge key="h" tone={s.corePushHealthy ? 'ok' : 'bad'}>{s.corePushHealthy ? 'running' : 'stalled'}</Badge> : '—'],
              ['Last logged cycle', s?.coreDataPush.lastRun ? formatDateTime(s.coreDataPush.lastRun.startedAt) : 'None yet'],
              ['Records in last logged cycle', s?.coreDataPush.lastRun ? s.coreDataPush.lastRun.applicationsProcessed : '—'],
            ]}
          />
          <p className={ui.small + ' ' + ui.muted} style={{ padding: '10px 16px' }}>
            Phase 1 claims DISBURSED rows (FOR UPDATE SKIP LOCKED) into CORE_BANKING_PUSH; phase 2 inserts into NG_CORE_BANKING idempotently and moves each to EXIT. Idle cycles are not logged.
          </p>
        </Panel>
      </div>
      {hasRole('ADMIN') && schedule.data && <ScheduleEditor current={schedule.data} />}
      <Tabs
        active={tab}
        onChange={setTab}
        tabs={[
          { key: 'runs', label: 'Run history', count: runs.data?.length },
          { key: 'alerts', label: 'Alerts', count: alerts.data?.length },
          { key: 'exports', label: 'CSV exports', count: s?.exports.length },
        ]}
      />
      {tab === 'runs' && (
        <Panel flush>
          <DataTable
            caption="utility_run"
            rows={runs.data}
            loading={runs.isLoading}
            error={runs.error}
            rowKey={(r) => r.runId}
            empty={<EmptyState title="No runs recorded yet" />}
            columns={[
              { key: 'id', header: 'Run', align: 'right', render: (r) => <span className="mono">{r.runId}</span> },
              { key: 'u', header: 'Utility', render: (r) => (r.utilityName === 'OVERDUE_REVIEW' ? 'Overdue Review' : 'CoreDataPush') },
              { key: 't', header: 'Trigger', render: (r) => r.triggerType.toLowerCase() },
              { key: 's', header: 'Started', render: (r) => formatDateTime(r.startedAt, false) },
              { key: 'c', header: 'Completed', render: (r) => formatDateTime(r.completedAt, false) },
              { key: 'r', header: 'Result', render: (r) => <Badge tone={RESULT_TONE[r.result]}>{r.result}</Badge> },
              { key: 'p', header: 'Processed', align: 'right', render: (r) => <span className="mono">{r.applicationsProcessed}</span> },
              { key: 'a', header: 'Alerts', align: 'right', render: (r) => <span className="mono">{r.alertsCreated}</span> },
              { key: 'b', header: 'By', render: (r) => <span className="mono" style={{ fontSize: 12 }}>{r.triggeredBy}</span> },
              { key: 'e', header: 'Note', render: (r) => <span className={ui.small}>{r.errorMessage ?? (r.filePath ? r.filePath.split(/[\\/]/).pop() : '')}</span> },
            ]}
          />
        </Panel>
      )}
      {tab === 'alerts' && (
        <Panel flush>
          <DataTable
            caption="system_alerts"
            rows={alerts.data}
            loading={alerts.isLoading}
            error={alerts.error}
            rowKey={(a) => a.alertId}
            empty={<EmptyState title="No alerts">Alerts appear when a review waits longer than the threshold.</EmptyState>}
            columns={[
              { key: 'n', header: 'Application', render: (a) => <a href={`/applications/${a.applicationId}`} className="mono">{a.applicationNumber}</a> },
              { key: 'c', header: 'Customer', render: (a) => a.customerName },
              { key: 't', header: 'Type', render: (a) => <Badge tone="warn">{a.alertType}</Badge> },
              { key: 'd', header: 'Date', render: (a) => formatDate(a.alertDate) },
              { key: 'x', header: 'Details', render: (a) => <span className={ui.small}>{a.details}</span> },
              {
                key: 'k',
                header: 'Acknowledged',
                render: (a) =>
                  a.acknowledgedBy ? (
                    <span className={ui.small}>{a.acknowledgedBy}, {formatDateTime(a.acknowledgedAt, false)}</span>
                  ) : hasRole('REVIEWER', 'ADMIN') ? (
                    <Button size="sm" onClick={() => ack.mutate(a.alertId)}>Acknowledge</Button>
                  ) : (
                    '—'
                  ),
              },
            ]}
          />
        </Panel>
      )}
      {tab === 'exports' && (
        <Panel flush>
          <DataTable
            caption="CSV exports"
            rows={s?.exports}
            loading={status.isLoading}
            rowKey={(e) => e.name}
            empty={<EmptyState title="No CSV files yet">Each Overdue Review run writes pending_reviews_yyyyMMdd.csv.</EmptyState>}
            columns={[
              { key: 'n', header: 'File', render: (e) => <a href={`/api/v1/utilities/exports/${e.name}`} className="mono">{e.name}</a> },
              { key: 's', header: 'Size', align: 'right', render: (e) => <span className="mono">{(e.sizeBytes / 1024).toFixed(1)} KB</span> },
              { key: 'm', header: 'Written', render: (e) => formatDateTime(e.modifiedAt) },
            ]}
          />
        </Panel>
      )}
    </>
  );
}

function ScheduleEditor({ current }: { current: { overdueRunTime: string; corePushIntervalSeconds: number } }) {
  const qc = useQueryClient();
  const toast = useToast();
  const [time, setTime] = useState(current.overdueRunTime.slice(0, 5));
  const [interval, setInterval] = useState(String(current.corePushIntervalSeconds));
  const [error, setError] = useState<string | null>(null);
  const save = useMutation({
    mutationFn: () => api.put('/api/v1/admin/schedule', { overdueRunTime: time, corePushIntervalSeconds: Number(interval) }),
    onSuccess: () => {
      toast('Schedule saved; utilities re-scheduled');
      void qc.invalidateQueries();
    },
    onError: (e) => setError(e instanceof ApiError ? Object.values(e.fieldMap())[0] ?? e.message : 'Failed'),
  });
  return (
    <Panel title="Schedule" sub="Administrator only. Changes take effect immediately and are audited." className="no-print">
      <div className={ui.row} style={{ alignItems: 'flex-end', gap: 12, flexWrap: 'wrap' }}>
        <Field label="Overdue Review daily at (IST)" htmlFor="s-time">
          <TimeInput id="s-time" value={time} onChange={setTime} />
        </Field>
        <Field label="CoreDataPush interval (seconds)" htmlFor="s-int">
          <TextInput id="s-int" inputMode="numeric" value={interval} onChange={(e) => setInterval(e.target.value.replace(/\D/g, ''))} style={{ width: 140 }} />
        </Field>
        <Button variant="dark" onClick={() => save.mutate()} busy={save.isPending}>Save schedule</Button>
      </div>
      {error && <div style={{ marginTop: 10 }}><Callout tone="bad">{error}</Callout></div>}
    </Panel>
  );
}
