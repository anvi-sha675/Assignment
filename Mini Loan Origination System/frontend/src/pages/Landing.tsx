import { ClipboardList, FileCheck2, Landmark, ListChecks, ShieldCheck, Workflow } from 'lucide-react';
import p from './pages.module.css';
import { PublicShell, usePublicConfig } from '../components/Public';
import { ButtonLink } from '../components/ui';
import { useDocumentTitle } from '../lib/hooks';

const STAGES: Array<[string, string, string]> = [
  ['01', 'Application', 'Capture and KYC'],
  ['02', 'Eligibility', 'EMI and FOIR'],
  ['03', 'Review', 'Maker–checker'],
  ['04', 'Credit approval', 'Application Form'],
  ['05', 'Disbursement', 'Reconciled'],
  ['06', 'Core banking', 'Push and exit'],
];

const CAPABILITIES: Array<{ icon: typeof ShieldCheck; title: string; body: string }> = [
  {
    icon: ListChecks,
    title: 'Eligibility with exact arithmetic',
    body: 'EMI and FOIR are computed at full precision against the rule set in force, and the rules applied are stored with the application so a decision can always be explained.',
  },
  {
    icon: Workflow,
    title: 'Maker–checker at every stage',
    body: 'The officer who submits an application is never the one who reviews it. Credit approval and disbursement are separate authorities with their own queues.',
  },
  {
    icon: FileCheck2,
    title: 'Documents on approval',
    body: 'Credit approval generates the Application Form before any money moves, and disbursement produces a receipt that reconciles against the sanctioned amount.',
  },
  {
    icon: ShieldCheck,
    title: 'Controlled access',
    body: 'Accounts are issued by a branch administrator with explicit roles. Sessions end after inactivity and repeated failed sign-ins lock the account.',
  },
  {
    icon: ClipboardList,
    title: 'A complete audit trail',
    body: 'Every state change records who acted, when, and on what basis, so the file can be reconstructed end to end long after the case has closed.',
  },
  {
    icon: Landmark,
    title: 'Registers and reports',
    body: 'Ready-made registers cover the application book, product and branch pipelines, disbursement summaries and follow-up lists, each exportable to CSV or Excel.',
  },
];

const FACTS: Array<[string, string]> = [
  ['6', 'Stages from application to exit'],
  ['2', 'Loan products: Personal and Education'],
  ['8', 'Reports and registers'],
  ['15 min', 'Idle session timeout'],
];

export function LandingPage() {
  useDocumentTitle('Loan Origination System');
  const config = usePublicConfig();
  const brand = config.data?.brand ?? 'Sanchay LOS';

  return (
    <PublicShell brand={brand} profile={config.data?.profile}>
      <section className={p.hero}>
        <div className={p.heroInner}>
          <div>
            <div className={p.heroEyebrow}>Loan origination</div>
            <h1 className={p.heroTitle}>Every rupee, from application to core banking, on one auditable trail.</h1>
            <p className={p.heroLead}>
              {brand} carries Personal and Education loan cases through capture, eligibility, review, credit approval and
              disbursement — with the arithmetic, the authority and the evidence recorded at each step.
            </p>
            <div className={p.heroActions}>
              <ButtonLink to="/login" variant="primary" className={p.heroCta}>
                Sign in to your account
              </ButtonLink>
              <ButtonLink to="/signup">Create an account</ButtonLink>
            </div>
            <p className={p.heroNote}>Accounts are issued by your branch administrator.</p>
          </div>
          <div className={p.heroPanel}>
            <div className={p.heroPanelTitle}>The case lifecycle</div>
            <ol className={p.heroStages}>
              {STAGES.map(([no, name, note]) => (
                <li key={no} className={p.heroStage}>
                  <span className={p.heroStageNo}>{no}</span>
                  <span>{name}</span>
                  <span className={p.heroStageNote}>{note}</span>
                </li>
              ))}
            </ol>
          </div>
        </div>
      </section>

      <div className={p.factStrip}>
        <div className={p.factInner}>
          {FACTS.map(([value, label]) => (
            <div key={label} className={p.fact}>
              <div className={p.factValue}>{value}</div>
              <div className={p.factLabel}>{label}</div>
            </div>
          ))}
        </div>
      </div>

      <section className={p.section}>
        <div className={p.sectionHead}>
          <h2 className={p.sectionTitle}>Built for the people who carry the file</h2>
          <p className={p.sectionLead}>
            Branch, credit and operations teams work the same case from different desks. The system keeps the separation of
            duties that lending requires, and records the basis for every decision.
          </p>
        </div>
        <div className={p.cardGrid}>
          {CAPABILITIES.map(({ icon: Icon, title, body }) => (
            <article key={title} className={p.card}>
              <Icon size={22} strokeWidth={1.75} className={p.cardIcon} aria-hidden="true" />
              <h3 className={p.cardTitle}>{title}</h3>
              <p className={p.cardBody}>{body}</p>
            </article>
          ))}
        </div>
      </section>
    </PublicShell>
  );
}
