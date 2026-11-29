import { useState } from 'react';
import { useMutation, useQuery } from '@tanstack/react-query';
import { ChevronDown, ChevronRight, FlaskConical, Play } from 'lucide-react';
import p from './pages.module.css';
import { Badge, Button, Callout, EmptyState, PageHeader, Panel, Skeleton, ui } from '../components/ui';
import { api } from '../lib/api';
import { useDocumentTitle, useMeta } from '../lib/hooks';

interface Scenario {
  id: string;
  title: string;
  requirement: string;
}
interface Result extends Scenario {
  passed: boolean;
  expected: string[];
  actual: string[];
  history: string[];
  durationMs: number;
  error: string | null;
}
interface RunResponse {
  results: Result[];
  passed: number;
  total: number;
  evidenceFile: string;
  schema: string;
}

export function VerificationPage() {
  useDocumentTitle('Verification Center');
  const meta = useMeta();
  const catalogue = useQuery({ queryKey: ['verification'], queryFn: () => api.get<Scenario[]>('/api/v1/verification/scenarios'), enabled: meta.data?.profile === 'demo' });
  const [results, setResults] = useState<Record<string, Result>>({});
  const [last, setLast] = useState<RunResponse | null>(null);
  const [open, setOpen] = useState<Record<string, boolean>>({});
  const run = useMutation({
    mutationFn: (scenario?: string) => api.post<RunResponse>(`/api/v1/verification/run${scenario ? `?scenario=${scenario}` : ''}`),
    onSuccess: (r) => {
      setLast(r);
      setResults((prev) => ({ ...prev, ...Object.fromEntries(r.results.map((x) => [x.id, x])) }));
      if (r.results.length === 1) setOpen((o) => ({ ...o, [r.results[0].id]: true }));
    },
  });
  if (meta.data && meta.data.profile !== 'demo') {
    return <EmptyState title="The Verification Center is only available in the demo profile" />;
  }
  return (
    <>
      <PageHeader
        eyebrow="Demo profile"
        title="Verification Center"
        description="Runs the mandatory demonstration scenarios against an isolated schema (los_verify) that is dropped and re-created on every run, so live data is never touched. Each run writes a timestamped HTML evidence report to docs/evidence."
        actions={
          <Button variant="primary" icon={<FlaskConical />} busy={run.isPending && !run.variables} onClick={() => run.mutate(undefined)}>
            Run all scenarios
          </Button>
        }
      />
      {run.isError && <Callout tone="bad">{(run.error as Error).message}</Callout>}
      {last && (
        <div style={{ marginBottom: 16 }}>
          <Callout tone={last.passed === last.total ? 'ok' : 'bad'} title={`${last.passed} of ${last.total} passed`}>
            Schema <span className="mono">{last.schema}</span> {'·'} evidence <span className="mono">docs/evidence/{last.evidenceFile}</span>
          </Callout>
        </div>
      )}
      <Panel flush title="Scenarios" sub="Expected vs actual for each check, plus the application_history rows produced">
        {!catalogue.data ? (
          <div style={{ padding: 16 }}>
            <Skeleton height={300} />
          </div>
        ) : (
          catalogue.data.map((s) => {
            const r = results[s.id];
            const isOpen = open[s.id];
            return (
              <div key={s.id} className={p.scenario}>
                <div className={p.scenarioHead}>
                  <span className="mono" style={{ fontWeight: 600 }}>{s.id}</span>
                  <button type="button" onClick={() => setOpen((o) => ({ ...o, [s.id]: !o[s.id] }))} style={{ border: 'none', background: 'none', textAlign: 'left', cursor: 'pointer', padding: 0, display: 'flex', alignItems: 'center', gap: 6 }} aria-expanded={!!isOpen} disabled={!r}>
                    {r ? isOpen ? <ChevronDown size={14} /> : <ChevronRight size={14} /> : null}
                    <span>
                      <span style={{ fontWeight: 500 }}>{s.title}</span>
                      <span className={ui.small + ' ' + ui.muted} style={{ display: 'block' }}>
                        {s.requirement}
                      </span>
                    </span>
                  </button>
                  <span>{r ? <Badge tone={r.passed ? 'ok' : 'bad'}>{r.passed ? `PASS · ${r.durationMs} ms` : 'FAIL'}</Badge> : <Badge>not run</Badge>}</span>
                  <Button size="sm" icon={<Play />} busy={run.isPending && run.variables === s.id} onClick={() => run.mutate(s.id)}>
                    Run
                  </Button>
                </div>
                {r && isOpen && (
                  <div className={p.scenarioBody}>
                    {r.expected.map((e, i) => (
                      <div key={i} className={p.evidenceRow}>
                        <span>{e}</span>
                        <span className="mono" style={{ fontSize: 12, color: r.actual[i]?.startsWith('PASS') ? 'var(--ok)' : 'var(--bad)' }}>
                          {r.actual[i]}
                        </span>
                      </div>
                    ))}
                    {r.error && <Callout tone="bad">{r.error}</Callout>}
                    {r.history.length > 0 && <pre className={p.historyPre}>{r.history.join('\n')}</pre>}
                  </div>
                )}
              </div>
            );
          })
        )}
      </Panel>
    </>
  );
}
