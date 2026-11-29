import { useQuery } from '@tanstack/react-query';
import { Badge, DataTable, EmptyState, Field, PageHeader, Pagination, Panel, Select, TextInput, ui } from '../components/ui';
import { DateInput } from '../components/DateInput';
import { api, qs } from '../lib/api';
import { formatDate, formatDateTime } from '../lib/format';
import { useDocumentTitle, useUrlFilters } from '../lib/hooks';
import type { AuditEvent, Page } from '../lib/types';

export function AuditPage() {
  useDocumentTitle('Audit log');
  const [f, setF] = useUrlFilters(['type', 'user', 'from', 'to', 'page'] as const);
  const page = Number(f.page || 0);
  const types = useQuery({ queryKey: ['audit-types'], queryFn: () => api.get<string[]>('/api/v1/admin/audit-log/types') });
  const q = useQuery({
    queryKey: ['audit', f],
    queryFn: () => api.get<Page<AuditEvent>>(`/api/v1/admin/audit-log${qs({ type: f.type, user: f.user, from: f.from, to: f.to, page, size: 50 })}`),
    placeholderData: (prev) => prev,
  });
  return (
    <>
      <PageHeader eyebrow="Control" title="Audit log" description="Security events: sign-ins and failures, lockouts, configuration, business-date and user changes, exports, KYC reveals. Times are real IST wall-clock time." />
      <Panel flush>
        <div className={ui.filterBar}>
          <Field label="Event" htmlFor="au-type">
            <Select id="au-type" value={f.type} onChange={(e) => setF({ type: e.target.value })}>
              <option value="">All</option>
              {types.data?.map((t) => (
                <option key={t} value={t}>
                  {t}
                </option>
              ))}
            </Select>
          </Field>
          <Field label="User code" htmlFor="au-user">
            <TextInput id="au-user" className="mono" value={f.user} onChange={(e) => setF({ user: e.target.value.toUpperCase() })} />
          </Field>
          <Field label="From" htmlFor="au-from">
            <DateInput id="au-from" value={f.from} onChange={(v) => setF({ from: v })} />
          </Field>
          <Field label="To" htmlFor="au-to">
            <DateInput id="au-to" value={f.to} onChange={(v) => setF({ to: v })} />
          </Field>
        </div>
        <DataTable
          caption="Audit log"
          rows={q.data?.items}
          loading={q.isLoading}
          error={q.error}
          onRetry={() => void q.refetch()}
          rowKey={(e) => e.auditId}
          empty={<EmptyState title="No events match" />}
          columns={[
            { key: 't', header: 'When (IST)', render: (e) => formatDateTime(e.occurredAt, false) },
            { key: 'bd', header: 'Business date', render: (e) => formatDate(e.businessDate) },
            { key: 'e', header: 'Event', render: (e) => <span className="mono" style={{ fontSize: 12 }}>{e.eventType}</span> },
            { key: 'u', header: 'User', render: (e) => <span className="mono">{e.userCode ?? '—'}</span> },
            { key: 'o', header: 'Outcome', render: (e) => <Badge tone={e.outcome === 'SUCCESS' ? 'ok' : 'bad'}>{e.outcome.toLowerCase()}</Badge> },
            { key: 'g', header: 'Target', render: (e) => <span className="mono" style={{ fontSize: 12 }}>{e.target}</span> },
            { key: 'd', header: 'Details', render: (e) => <span className={ui.small}>{e.details}</span> },
            { key: 'ip', header: 'IP', render: (e) => <span className="mono" style={{ fontSize: 12 }}>{e.ipAddress}</span> },
          ]}
        />
        {q.data && <Pagination page={page} size={50} total={q.data.total} totalPages={q.data.totalPages} onPage={(pg) => setF({ page: pg }, false)} />}
      </Panel>
    </>
  );
}
