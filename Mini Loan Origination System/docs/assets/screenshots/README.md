# Screenshots

Captured automatically by the Playwright end-to-end run against the real application on
fresh demo data, so they are evidence rather than mock-ups. The files live in
[`../../evidence/`](../../evidence/) because the test run writes them there; this page is
the index.

| File | Screen | What it demonstrates |
|---|---|---|
| [`ui-01-dashboard.png`](../../evidence/ui-01-dashboard.png) | Dashboard | KPIs, the disbursement trend, priority work, the business-date badge |
| [`ui-02-wizard-live-assessment.png`](../../evidence/ui-02-wizard-live-assessment.png) | New application | Eligibility, EMI and FOIR recalculated as the officer types |
| [`ui-03-application-under-review.png`](../../evidence/ui-03-application-under-review.png) | Application detail | Stage tracker and the rule checklist after submission |
| [`ui-04-review-queue.png`](../../evidence/ui-04-review-queue.png) | Review queue | Days waiting, with due-today and overdue ageing |
| [`ui-05-application-form-generated.png`](../../evidence/ui-05-application-form-generated.png) | Documents tab | The Application Form PDF produced on credit approval |
| [`ui-06-disbursement-queue.png`](../../evidence/ui-06-disbursement-queue.png) | Disbursement queue | Credit-approved loans awaiting payout |
| [`ui-07-disburse-confirm.png`](../../evidence/ui-07-disburse-confirm.png) | Disburse modal | Typed confirmation, the amount locked to the approved amount |
| [`ui-08-receipt.png`](../../evidence/ui-08-receipt.png) | Receipt | The disbursement reference and the printable receipt |
| [`ui-09-core-banking-reconciliation.png`](../../evidence/ui-09-core-banking-reconciliation.png) | Core banking | LOS reconciled against `ng_core_banking` |
| [`ui-10-history-timeline.png`](../../evidence/ui-10-history-timeline.png) | History tab | All seven history rows naming four officers and the system |
| [`ui-11-rejected-at-submission.png`](../../evidence/ui-11-rejected-at-submission.png) | Application detail | The rejection panel listing every failed rule |
| [`ui-12-duplicate-mobile.png`](../../evidence/ui-12-duplicate-mobile.png) | Customer drawer | The duplicate-mobile card naming the existing customer |
| [`ui-13-report-pipeline.png`](../../evidence/ui-13-report-pipeline.png) | Reports | A pipeline report with totals and a chart |
| [`ui-14-view-sql.png`](../../evidence/ui-14-view-sql.png) | Reports | The View SQL drawer showing the exact parameterised query |
| [`ui-15-utilities.png`](../../evidence/ui-15-utilities.png) | Utilities | Schedules, the run log, alerts and CSV exports |
| [`ui-16-admin-product-rules.png`](../../evidence/ui-16-admin-product-rules.png) | Administration | The product-rules diff view with a mandatory change reason |
| [`ui-17-verification-center.png`](../../evidence/ui-17-verification-center.png) | Verification Center | Fourteen scenarios passing on the isolated schema |

Referenced from [18_FRONTEND_USER_GUIDE.md](../../18_FRONTEND_USER_GUIDE.md) and
[17_TEST_RESULTS.md](../../17_TEST_RESULTS.md).

## Regenerating

```powershell
cd frontend; npx playwright install chromium; $env:E2E_BASE_URL = 'http://localhost:8080'; npx playwright test
```

The run needs the full web application up on **untouched demo data**, because the tests
create records and expect the seeded drafts to be unchanged. It overwrites every file in
`docs/evidence/`, and it changes the demo data — it disburses a new loan and rejects one
seeded draft. Recreate the database to reset the demonstration.
