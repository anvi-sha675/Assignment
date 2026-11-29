import { useParams } from 'react-router-dom';
import { useQuery } from '@tanstack/react-query';
import { ArrowLeft, Download, Printer } from 'lucide-react';
import p from './pages.module.css';
import { Monogram } from '../components/Brand';
import { AnchorButton, Button, ButtonLink, ErrorState, KeyValue, Money, Skeleton, ui } from '../components/ui';
import { RuleChecklist } from '../components/domain';
import { api } from '../lib/api';
import { formatDate, formatDateTime, formatIndian, percent } from '../lib/format';
import { useDocumentTitle } from '../lib/hooks';
import type { ApplicationDetail, CustomerDetail, HistoryItem, Receipt } from '../lib/types';

function Toolbar({ back, pdf }: { back: string; pdf: string }) {
  return (
    <div className={`${ui.row} no-print`} style={{ maxWidth: 820, margin: '20px auto 12px', padding: '0 4px' }}>
      <ButtonLink to={back} size="sm" icon={<ArrowLeft />}>Back</ButtonLink>
      <span style={{ flex: 1 }} />
      <AnchorButton href={pdf} size="sm" icon={<Download />}>Download PDF</AnchorButton>
      <Button size="sm" variant="primary" icon={<Printer />} onClick={() => window.print()}>Print</Button>
    </div>
  );
}

/** HTML print view of the Application Form (the PDF is the stored record). */
export function ApplicationFormPrint() {
  const { id } = useParams();
  const app = useQuery({ queryKey: ['application', id], queryFn: () => api.get<ApplicationDetail>(`/api/v1/applications/${id}`) });
  const cust = useQuery({ queryKey: ['customer', String(app.data?.customerId)], queryFn: () => api.get<{ customer: CustomerDetail }>(`/api/v1/customers/${app.data?.customerId}`), enabled: !!app.data });
  const history = useQuery({ queryKey: ['application', id, 'history'], queryFn: () => api.get<HistoryItem[]>(`/api/v1/applications/${id}/history`) });
  useDocumentTitle(app.data ? `Application Form ${app.data.applicationNumber}` : 'Application Form');
  if (app.error) return <ErrorState error={app.error} />;
  const a = app.data;
  const c = cust.data?.customer;
  return (
    <div style={{ padding: '0 16px 40px' }}>
      <Toolbar back={`/applications/${id}?tab=documents`} pdf={`/api/v1/applications/${id}/form.pdf?download=true`} />
      {!a || !c ? (
        <div style={{ maxWidth: 820, margin: '0 auto' }}>
          <Skeleton height={600} />
        </div>
      ) : (
        <article className={p.doc}>
          <header className={p.docHead}>
            <div style={{ display: 'flex', gap: 12, alignItems: 'center' }}>
              <Monogram size={36} />
              <div>
                <div style={{ fontSize: 11, letterSpacing: '0.1em', color: '#a8821f' }}>SANCHAY LOS</div>
                <div className={p.docTitle}>Loan Application Form</div>
              </div>
            </div>
            <div style={{ textAlign: 'right', fontSize: 12 }}>
              <div className="mono" style={{ fontSize: 14 }}>{a.applicationNumber}</div>
              <div>Branch {a.branchCode} {a.branchName}</div>
              <div>Credit approved {formatDateTime(a.creditApprovedAt)}</div>
            </div>
          </header>
          <div className={p.docBody}>
            <section className={p.docSection}>
              <h3>1. Applicant</h3>
              <KeyValue items={[['Customer ID', c.customerCode], ['Full name', c.fullName], ['Date of birth', `${formatDate(c.dateOfBirth)} (age ${c.age})`], ['Mobile', c.mobileMasked], ['Address', `${c.addressLine1}${c.addressLine2 ? ', ' + c.addressLine2 : ''}, ${c.city}, ${c.state} ${c.pinCode}`], ['PAN / Aadhaar', `${c.panMasked} / ${c.aadhaarMasked}`]]} />
            </section>
            <section className={p.docSection}>
              <h3>2. Loan request</h3>
              <KeyValue items={[['Product', a.product], ['Requested amount', <Money key="a" value={a.requestedAmount} />], ['Tenure', `${a.tenureMonths} months`], ['Monthly net income', <Money key="i" value={a.monthlyIncome} />], ['Existing obligations', <Money key="o" value={a.existingMonthlyObligations} />], ['Co-borrower', a.coBorrowerName ?? 'None']]} />
            </section>
            <section className={p.docSection}>
              <h3>3. Eligibility assessment</h3>
              <KeyValue items={[['Interest rate', `${formatIndian(a.annualInterestRate, 2)}% p.a.`], ['EMI', <Money key="e" value={a.proposedEmi} />], ['FOIR', percent(a.foirPercentage)], ['Eligible', a.eligible ? 'Yes' : 'No']]} />
              <div style={{ marginTop: 8 }}>
                <RuleChecklist checks={a.checks} />
              </div>
            </section>
            <section className={p.docSection}>
              <h3>4. Approval</h3>
              <KeyValue items={[['Reviewer', `${a.reviewerCode} on ${formatDateTime(a.decidedAt)}`], ['Approved amount', <Money key="ap" value={a.approvedAmount} />], ['Credit officer', `${a.creditApprovedBy} on ${formatDateTime(a.creditApprovedAt)}`], ['Remarks', a.decisionReason ?? '—']]} />
            </section>
            <section className={p.docSection}>
              <h3>Audit trail</h3>
              <table style={{ width: '100%', fontSize: 12, borderCollapse: 'collapse' }}>
                <tbody>
                  {(history.data ?? []).map((h) => (
                    <tr key={h.id}>
                      <td style={{ padding: '4px 0', borderBottom: '1px solid var(--line)' }}>{formatDateTime(h.performedAt)}</td>
                      <td style={{ borderBottom: '1px solid var(--line)' }}>{h.action}</td>
                      <td className="mono" style={{ borderBottom: '1px solid var(--line)' }}>{h.oldStatus ?? '-'} {'→'} {h.newStatus}</td>
                      <td className="mono" style={{ borderBottom: '1px solid var(--line)' }}>{h.performedBy}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </section>
            <div className={p.signRow}>
              <div>Loan officer: {a.createdBy}</div>
              <div>Reviewer: {a.reviewerCode}</div>
              <div>Credit officer: {a.creditApprovedBy}</div>
            </div>
          </div>
        </article>
      )}
    </div>
  );
}

/** Printable disbursement receipt. */
export function ReceiptPrint() {
  const { id } = useParams();
  const r = useQuery({ queryKey: ['receipt', id], queryFn: () => api.get<Receipt>(`/api/v1/applications/${id}/receipt`) });
  useDocumentTitle(r.data ? `Receipt ${r.data.reference}` : 'Receipt');
  if (r.error) return <ErrorState error={r.error} />;
  const x = r.data;
  return (
    <div style={{ padding: '0 16px 40px' }}>
      <Toolbar back={`/applications/${id}?tab=disbursement`} pdf={`/api/v1/applications/${id}/receipt.pdf?download=true`} />
      {!x ? (
        <div style={{ maxWidth: 820, margin: '0 auto' }}>
          <Skeleton height={360} />
        </div>
      ) : (
        <article className={p.doc}>
          <header className={p.docHead}>
            <div style={{ display: 'flex', gap: 12, alignItems: 'center' }}>
              <Monogram size={36} />
              <div>
                <div style={{ fontSize: 11, letterSpacing: '0.1em', color: '#a8821f' }}>SANCHAY LOS</div>
                <div className={p.docTitle}>Disbursement receipt</div>
              </div>
            </div>
            <div style={{ textAlign: 'right' }}>
              <div className="mono" style={{ fontSize: 15 }}>{x.reference}</div>
              <div style={{ fontSize: 12 }}>{formatDateTime(x.disbursedAt)}</div>
            </div>
          </header>
          <div className={p.docBody}>
            <div style={{ padding: '22px 0 10px' }}>
              <div className={ui.small + ' ' + ui.muted}>Amount disbursed</div>
              <div style={{ fontSize: 34, fontFamily: 'var(--font-mono)', fontWeight: 600, letterSpacing: '-0.03em' }}>
                <Money value={x.amount} />
              </div>
            </div>
            <KeyValue
              items={[
                ['Application', <span className="mono" key="a">{x.applicationNumber}</span>],
                ['Customer', `${x.customerName} (${x.customerCode})`],
                ['Product', x.product],
                ['Reference', <span className="mono" key="r">{x.reference}</span>],
                ['Date and time', formatDateTime(x.disbursedAt)],
                ['Branch', `${x.branchCode} ${x.branchName}`],
                ['Disbursed by', x.disbursedBy],
                ['Status', 'Simulated disbursement completed'],
              ]}
            />
            <p className={ui.small + ' ' + ui.muted} style={{ marginTop: 16 }}>
              The record is pushed to NG_CORE_BANKING by the CoreDataPush utility. This receipt can be printed or downloaded as PDF.
            </p>
          </div>
        </article>
      )}
    </div>
  );
}
