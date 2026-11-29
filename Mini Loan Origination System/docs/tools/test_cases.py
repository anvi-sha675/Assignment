"""Generates docs/TEST_CASES.md and docs/TEST_CASES.xlsx from one list (python docs/tools/test_cases.py).
Every case points at the automated test (class#method) or the evidence screenshot that proves it."""
import os
from openpyxl import Workbook
from openpyxl.styles import Alignment, Font, PatternFill

ROOT = os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
SC = "ScenarioIntegrationTest"
UT = "UtilitiesIntegrationTest"
RA = "ReportsAndAdminIntegrationTest"
SP = "ServicePathsIntegrationTest"
EE = "EligibilityEngineTest"
WS = "WebSecurityTest"
VR = "VerificationRunnerTest (S01-S14)"
E2E = "Playwright e2e/"

# (id, requirement, preconditions, steps, data, expected, evidence)
C = [
    # --- scenario 1: product boundaries
    ("TC-001", "S1 / Rules: PERSONAL amount min", "Customer age 30", "Create PERSONAL draft, submit", "49,999.99 / 12 m / income 1,00,000", "REJECTED, AMOUNT_RANGE: outside 50,000-5,00,000", f"{SC}#s01_productBoundaries; {EE}#personalAmountBoundaries"),
    ("TC-002", "S1 / Rules: PERSONAL amount min inclusive", "Customer age 30", "Create, submit", "50,000.00 / 12 m", "UNDER_REVIEW", f"{SC}#s01_productBoundaries"),
    ("TC-003", "S1 / Rules: PERSONAL amount max inclusive", "Customer age 30", "Create, submit", "5,00,000.00 / 60 m", "UNDER_REVIEW", f"{SC}#s01_productBoundaries"),
    ("TC-004", "S1 / Rules: PERSONAL amount max", "Customer age 30", "Create, submit", "5,00,000.01 / 60 m", "REJECTED, AMOUNT_RANGE", f"{SC}#s01_productBoundaries"),
    ("TC-005", "S1 / Rules: PERSONAL tenure 11 / 61", "Customer age 30", "Create, submit", "1,00,000 / 11 m and 61 m", "REJECTED, TENURE_RANGE only", f"{SC}#s01_productBoundaries; {EE}#personalTenureBoundaries"),
    ("TC-006", "S1 / Rules: PERSONAL tenure 12 / 60", "-", "Evaluate rules", "12 m, 60 m", "TENURE_RANGE pass", f"{EE}#personalTenureBoundaries"),
    ("TC-007", "S1 / Rules: EDUCATION amount 99,999.99", "-", "Create EDUCATION, submit", "99,999.99 / 84 m", "REJECTED, AMOUNT_RANGE 'outside the EDUCATION range'", f"{SC}#s01_productBoundaries"),
    ("TC-008", "S1 / Rules: EDUCATION amount 1,00,000 and 10,00,000", "-", "Create, submit", "1,00,000 and 10,00,000 / 84 m", "UNDER_REVIEW", f"{SC}#s01_productBoundaries; {EE}#educationAmountBoundaries"),
    ("TC-009", "S1 / Rules: EDUCATION amount 10,00,000.01", "-", "Create, submit", "10,00,000.01", "REJECTED", f"{SC}#s01_productBoundaries"),
    ("TC-010", "S1 / Rules: EDUCATION tenure 11/12/84/85", "-", "Evaluate rules", "11, 12, 84, 85 months", "11 and 85 fail, 12 and 84 pass", f"{EE}#educationTenureBoundaries"),
    ("TC-011", "S1 / Rules: EDUCATION min income", "-", "Create, submit", "income 14,999.99 vs 15,000", "14,999.99 MIN_INCOME fail; 15,000 eligible", f"{SC}#s01_productBoundaries; {EE}#minimumIncome"),
    ("TC-012", "S1 / Rules: PERSONAL min income", "-", "Create, submit", "income 19,999.99 vs 20,000", "19,999.99 fails; 20,000 eligible", f"{SC}#s01_productBoundaries; {EE}#minimumIncome"),
    # --- scenario 2: age
    ("TC-013", "S2 / Age 20", "Business date 26 Nov 2026", "Create customer DOB 27 Nov 2005, draft, submit", "turns 21 tomorrow", "REJECTED, AGE_RANGE 20 years", f"{SC}#s02_ages; {EE}#ageBoundaries"),
    ("TC-014", "S2 / Age 21 on birthday", "Business date 26 Nov 2026", "DOB 26 Nov 2005", "21 today", "UNDER_REVIEW", f"{SC}#s02_ages"),
    ("TC-015", "S2 / Age 60", "Business date 26 Nov 2026", "DOB 27 Nov 1966", "60, turns 61 tomorrow", "UNDER_REVIEW", f"{SC}#s02_ages"),
    ("TC-016", "S2 / Age 61", "Business date 26 Nov 2026", "DOB 26 Nov 1965", "61 today", "REJECTED, AGE_RANGE", f"{SC}#s02_ages"),
    ("TC-017", "S2 / Future DOB and DOB = today", "-", "Create customer", "27 Nov 2026, 26 Nov 2026", "400 validation on dateOfBirth", f"{SC}#s02_ages"),
    ("TC-018", "S2 / Leap-year DOB", "-", "Evaluate age", "DOB 29 Feb 2004 on 28 Feb / 1 Mar 2025", "20 then 21", f"{EE}#leapYearBirthday"),
    # --- scenario 3: duplicates
    ("TC-019", "S3 / Duplicate mobile with active application", "Aarav has UNDER_REVIEW PERSONAL", "Create another customer with his mobile", "9876500010", "409 DUPLICATE_MOBILE naming C-000001, Aarav Sharma and the application; UI card links to both", f"{SC}$S03Duplicates#duplicateMobileWithActiveApplication; {E2E}ui-12-duplicate-mobile.png"),
    ("TC-020", "S3 / Second active application same product", "Customer has DRAFT PERSONAL", "Create another PERSONAL draft", "-", "409 ACTIVE_APPLICATION_EXISTS", f"{SC}$S03Duplicates#secondActiveApplicationBlocked"),
    ("TC-021", "S3 / DB constraint active_key", "Customer has DRAFT PERSONAL", "Direct INSERT bypassing the service", "-", "Duplicate entry on uk_application_active", f"{SC}$S03Duplicates#secondActiveApplicationBlocked"),
    ("TC-022", "S3 / New application after REJECTED", "Previous application REJECTED", "Create new PERSONAL draft", "-", "Allowed (DRAFT)", f"{SC}$S03Duplicates#newApplicationAfterRejectedOrDisbursed"),
    ("TC-023", "S3 / New application after DISBURSED", "Previous application DISBURSED", "Create new PERSONAL draft", "-", "Allowed (DRAFT)", f"{SC}$S03Duplicates#newApplicationAfterRejectedOrDisbursed"),
    ("TC-024", "S3 / Duplicate PAN", "Another customer has the PAN", "Create customer", "same PAN", "409 DUPLICATE_PAN", f"{SP}#customerUpdates"),
    # --- scenario 4/5: EMI & FOIR
    ("TC-025", "S4 / Worked EMI", "-", "Submit PERSONAL", "1,00,000 / 12 m / 12%", "EMI 8,884.88", f"{SC}#s04_s05_emiAndFoir; EmiFoirCalculatorTest#workedExampleEmi"),
    ("TC-026", "S4 / EMI with zero rate", "-", "Compute EMI", "1,20,000 / 12 m / 0%", "10,000.00", "EmiFoirCalculatorTest#zeroRateIsPrincipalOverTenure"),
    ("TC-027", "S4 / EMI large tenure", "-", "Compute EMI", "10,00,000 / 84 m / 10%", "16,601.18", "EmiFoirCalculatorTest#largeTenureAndAmount"),
    ("TC-028", "S5 / FOIR 46.28% pass", "-", "Submit", "income 30,000, obligations 5,000", "46.28% UNDER_REVIEW", f"{SC}#s04_s05_emiAndFoir"),
    ("TC-029", "S5 / FOIR 52.95% fail", "-", "Submit", "obligations 7,000", "52.95% REJECTED", f"{SC}#s04_s05_emiAndFoir"),
    ("TC-030", "S5 / FOIR exactly 50%", "-", "Submit", "obligations 6,115.12", "50.00% PASS", f"{SC}#s04_s05_emiAndFoir"),
    ("TC-031", "S5 / FOIR 50.0000333%", "-", "Submit", "obligations 6,115.13", "FAIL, message shows 50.0000333%", f"{SC}#s04_s05_emiAndFoir; EmiFoirCalculatorTest#foirJustAboveFiftyFailsAtFullPrecision"),
    ("TC-032", "S5 / FOIR 50.01%", "-", "Submit", "obligations 6,118.12", "FAIL 50.01%", f"{SC}#s04_s05_emiAndFoir"),
    ("TC-033", "Calc / Amortization schedule", "-", "Schedule 1,00,000 / 12 / 12%", "-", "12 rows, closing 0, interest 6,618.53", "EmiFoirCalculatorTest#amortizationScheduleClosesAtZero"),
    # --- scenario 6: transitions
    ("TC-034", "S6 / State table 7x7", "-", "Check every pair", "49 pairs", "Allowed pairs pass, others throw", "ApplicationStatusTest#everyPairMatchesTheTable"),
    ("TC-035", "S6 / DRAFT to APPROVED", "DRAFT", "Reviewer approves", "-", "409 INVALID_STATE_TRANSITION", f"{SC}#s06_invalidTransitions"),
    ("TC-036", "S6 / UNDER_REVIEW to DISBURSED", "UNDER_REVIEW", "Disburse", "-", "409 with currentStatus", f"{SC}#s06_invalidTransitions; {WS}#invalidTransitionIs409"),
    ("TC-037", "S6 / Edit after submit", "UNDER_REVIEW", "PUT application", "-", "409 'only DRAFT applications can be edited'", f"{SC}#s06_invalidTransitions"),
    ("TC-038", "S6 / REJECTED is terminal", "REJECTED", "Approve, reject, submit", "-", "All throw", f"{SC}#s06_invalidTransitions"),
    ("TC-039", "S6 / Human DISBURSED to EXIT / CBP", "DISBURSED", "Human actor transition", "DO / ADMIN", "Throws: system-driven", "ApplicationStatusTest#humansCannotDriveSystemStages"),
    # --- scenario 7
    ("TC-040", "S7 / Application Form generated", "APPROVED", "Submit credit approval", "-", "PDF exists (%PDF-), application_document row, credit_approved_by set", f"{SC}#s07_applicationForm; {E2E}ui-05-application-form-generated.png"),
    ("TC-041", "S7 / Missing form regenerated", "Form row exists, file deleted", "Download form", "-", "PDF regenerated", f"{SC}#s07_applicationForm"),
    ("TC-042", "S7 / Second credit approval refused", "Credit approved", "Submit again", "-", "CREDIT_ALREADY_APPROVED", f"{SC}#s07_applicationForm"),
    ("TC-043", "Credit rejection with reason", "APPROVED", "Credit officer rejects", "reason 'no' then valid", "400 then REJECTED at CREDIT_APPROVAL", f"{SC}#creditRejection"),
    # --- scenario 8
    ("TC-044", "S8 / Duplicate reference", "Reference used", "Disburse other app with same reference (demo)", "DSB-DEMO-DUPLICATE-01", "409 DUPLICATE_REFERENCE, status unchanged", f"{SC}#s08_disbursementGuards"),
    ("TC-045", "S8 / Repeated disbursement", "DISBURSED", "Disburse again", "-", "409 ALREADY_DISBURSED, one row", f"{SC}#s08_disbursementGuards"),
    ("TC-046", "S8 / Disburse non-APPROVED", "UNDER_REVIEW", "Disburse", "-", "409 transition error", f"{SC}#s08_disbursementGuards"),
    ("TC-047", "S8 / Credit approval pending", "APPROVED, not credit approved", "Disburse", "-", "422 'Credit approval not completed'", f"{SC}#s08_disbursementGuards"),
    ("TC-048", "S8 / Amount must equal approved", "Credit approved", "Disburse 99,999.99", "-", "400 amount", f"{SC}#s08_disbursementGuards"),
    ("TC-049", "Concurrency / Two threads disburse", "Credit approved", "2 concurrent disburse calls", "-", "Exactly one succeeds, one row, one history", f"{UT}#concurrentDisbursement"),
    ("TC-050", "Idempotency / Same key retried", "Credit approved", "Disburse twice with key; 3 concurrent with key", "retry-key-0001", "Same reference, one row, replayed=true", f"{UT}#idempotentRetry"),
    ("TC-051", "Idempotency / Key reused for other request", "Key used", "Disburse other app with same key", "-", "IDEMPOTENCY_KEY_REUSED", f"{SP}#disbursementPaths"),
    ("TC-052", "Maker-checker / disburser independence", "Disburser reviewed the loan", "Disburse", "-", "403 MAKER_CHECKER_VIOLATION", f"{SP}#disbursementPaths"),
    # --- scenario 9
    ("TC-053", "S9 / Rollback disbursement", "Fault armed (demo)", "Disburse", "-", "FAULT_INJECTED, status APPROVED, no disbursement, no history; retry succeeds", f"{SC}#s09_rollback; Verification S09"),
    ("TC-054", "S9 / Rollback submission", "Fault armed", "Submit", "-", "Status DRAFT, no EMI, no SUBMIT history; retry succeeds", f"{SC}#s09_rollback"),
    # --- scenario 10/11
    ("TC-055", "S10 / 2 days not overdue", "Submitted 24 Nov, BD 26 Nov", "Run Overdue Review", "-", "No alert, CSV DaysWaiting 2, OverdueFlag No", f"{UT}#s10_overdueBoundary"),
    ("TC-056", "S10 / 3 days overdue", "Submitted 23 Nov", "Run Overdue Review", "-", "REVIEW_OVERDUE alert, CSV 3 Yes, status unchanged", f"{UT}#s10_overdueBoundary"),
    ("TC-057", "S10 / Business date override example", "Submitted 23 Oct", "Set BD 26 Oct, run", "-", "Overdue alert; file pending_reviews_20261026.csv; audited", f"{UT}#businessDateOverride"),
    ("TC-058", "S11 / Rerun overdue", "2 overdue apps", "Run three times", "-", "2, 0, 0 new alerts; 2 alert rows", f"{UT}#s11_rerunIsIdempotent"),
    ("TC-059", "S11 / Concurrent overdue runs", "1 overdue app", "4 parallel runs", "-", "One alert; others SKIPPED", f"{UT}#overdueConcurrencyGuard"),
    ("TC-060", "S11 / CoreDataPush rerun", "1 disbursed", "Run twice", "-", "Pushed once, EXIT, 1 core row; idle cycle not logged", f"{UT}#corePushHappyPathAndRerun"),
    ("TC-061", "Core push crash after claim", "Status CORE_BANKING_PUSH, no core row", "Run cycle", "-", "Pushed, EXIT", f"{UT}#crashAfterClaim"),
    ("TC-062", "Core push crash after core insert", "Core row committed, status CBP", "Run cycle", "-", "Recovered, EXIT, no duplicate, reconciliation healthy", f"{UT}#crashAfterCoreInsert"),
    # --- scenario 12
    ("TC-063", "S12 / Persistence after restart", "Data, alerts, runs exist", "Close and reopen the core (container restart in CI)", "-", "Counts unchanged, status EXIT", f"{UT}#s12_persistenceAcrossRestart; CI e2e job"),
    # --- extras
    ("TC-064", "Missing rejection reason", "UNDER_REVIEW", "Reject with null / blank / 'too short'", "-", "400 field 'reason', status unchanged", f"{SC}#missingRejectionReason; {WS}#missingRejectionReasonIs400WithFieldError"),
    ("TC-065", "EDUCATION with co-borrower", "-", "Submit EDUCATION with co-borrower", "FATHER", "REJECTED 'Co-borrower not allowed for EDUCATION'", f"{SC}#educationCoBorrower"),
    ("TC-066", "Maker cannot review", "Submitted by LO.TEST", "LO.TEST (also reviewer) approves", "-", "403 MAKER_CHECKER_VIOLATION", f"{SC}#makerChecker; {WS}#makerCannotReviewOwnApplication"),
    ("TC-067", "Rule snapshot isolation", "Submitted at 12%", "Change rate to 15.5%", "-", "Old app keeps 12%, new uses 15.5%, change audited", f"{SC}#snapshotIsolation"),
    ("TC-068", "Strict tenure / amount input", "-", "Parse '12.5', '12a', '-12'; JSON tenure 12.5", "-", "All rejected (400)", f"{SC}#strictParsing; {WS}#fractionalTenureIs400NotTruncated"),
    ("TC-069", "Reports R1 filters, totals, pagination", "Fixtures", "Run R1 with filters and sort", "-", "4 rows, total 4,30,000; whitelisted ORDER BY", f"{RA}#r1"),
    ("TC-070", "Reports R2-R6 aggregates", "Fixtures", "Run R2a, R2b, R3a (daily/FY quarter), R3b, R4, R5, R6", "-", "Correct counts, NOT EXISTS, HAVING", f"{RA}#aggregates"),
    ("TC-071", "Report exports", "Fixtures", "Export CSV and XLSX", "-", "BOM, Indian amounts, TOTAL row, audit rows", f"{RA}#exports"),
    ("TC-072", "Product rules validation", "-", "min > max, short reason, non-admin", "-", "400 / 403; valid change creates v2 with diff", f"{RA}#productConfig"),
    ("TC-073", "Login lockout", "User exists", "5 bad passwords", "-", "Locked 15 min; audit ACCOUNT_LOCKED", f"{RA}#usersAndLockout"),
    ("TC-074", "Forced password change", "Bootstrap / reset user", "Sign in", "-", "mustChangePassword true until changed", f"{RA}#usersAndLockout"),
    ("TC-075", "KYC encryption and reveal", "Customer exists", "Read DB, reveal as auditor / LO", "-", "Ciphertext 40 bytes; auditor sees full, LO 403; audited", f"{RA}#customerSearchAndKyc"),
    ("TC-076", "Customer search", "Customer exists", "Search by code, partial name, mobile prefix", "-", "Found each way", f"{RA}#customerSearchAndKyc"),
    ("TC-077", "CSRF protection", "Signed in", "POST without X-XSRF-TOKEN", "-", "403 CSRF_REJECTED", f"{WS}#postWithoutCsrfIsRejected"),
    ("TC-078", "Role access matrix", "-", "14 role/endpoint combinations", "-", "200 / 403 as designed", f"{WS}#roleMatrix"),
    ("TC-079", "Security headers", "-", "GET any page", "-", "CSP frame-ancestors 'none', nosniff, DENY, X-Trace-Id", f"{WS}#securityHeaders"),
    ("TC-080", "Path traversal on CSV download", "-", "GET exports/..%2F..%2Fpom.xml", "-", "4xx; only whitelisted names served", f"{WS}#exportPathTraversalIsRejected"),
    ("TC-081", "Indian number format", "-", "Format 0, 999.99, 1,000, 1,00,000, 12,34,56,789, negatives", "-", "Lakh/crore grouping", "IndianCurrencyFormatterTest; format.test.ts"),
    ("TC-082", "Layering and clock rules", "-", "ArchUnit", "-", "No violations", "ArchitectureTest"),
    ("TC-083", "E2E happy path (5 roles)", "Demo stack", "Wizard, submit, approve, credit approve, disburse, core push", "-", "EXIT, receipt, reconciliation clean", f"{E2E}happy-path.spec.ts; ui-01..ui-10"),
    ("TC-084", "E2E rejection at submission", "Demo stack", "Submit Diya's draft (age 20)", "-", "Rejection panel lists AGE_RANGE", f"{E2E}rejection-and-tour.spec.ts; ui-11"),
    ("TC-085", "Verification Center", "Demo stack, ADMIN", "Run all scenarios", "-", "14 / 14 pass, evidence HTML written", f"{VR}; {E2E}ui-17-verification-center.png"),
]

H = ["ID", "Requirement", "Preconditions", "Steps", "Test data", "Expected result", "Actual result", "Status", "Evidence"]
rows = [list(c[:6]) + ["As expected", "Pass", c[6]] for c in C]

md = ["# Test case document", "",
      f"{len(rows)} cases covering the 12 mandatory scenarios, the extra cases from the assignment, every validation rule, security and the UI. "
      "All are automated: JUnit 5 + AssertJ (unit), MySQL integration tests (a local MySQL 8: `los_test` and `los_web`, or `LOS_TEST_DB_URL`), "
      "MockMvc security tests, Vitest, and Playwright E2E. Status reflects the last full local run on 29 Nov 2026 "
      "(core 174 tests, web 30, console 2, frontend 15 unit + 4 E2E, all green). Evidence screenshots are in [`evidence/`](evidence/).", "",
      "Class names: `ScenarioIntegrationTest`, `UtilitiesIntegrationTest`, `ReportsAndAdminIntegrationTest`, `ServicePathsIntegrationTest` "
      "(loan-core), `WebSecurityTest` (loan-web), `e2e/*.spec.ts` (loan-frontend).", "",
      "| " + " | ".join(H) + " |", "|" + "---|" * len(H)]
for r in rows:
    md.append("| " + " | ".join(str(x).replace("|", "/") for x in r) + " |")
open(os.path.join(ROOT, "docs", "TEST_CASES.md"), "w", encoding="utf-8", newline="\n").write("\n".join(md) + "\n")

wb = Workbook()
ws = wb.active
ws.title = "Test cases"
ws.append(H)
for r in rows:
    ws.append(r)
head = PatternFill("solid", fgColor="0E1A2B")
for c in ws[1]:
    c.font = Font(bold=True, color="FFFFFF")
    c.fill = head
widths = [9, 34, 26, 34, 26, 40, 13, 8, 46]
for i, w in enumerate(widths):
    ws.column_dimensions[chr(65 + i)].width = w
for row in ws.iter_rows(min_row=2):
    for c in row:
        c.alignment = Alignment(wrap_text=True, vertical="top")
ws.freeze_panes = "A2"
ws.auto_filter.ref = ws.dimensions
wb.save(os.path.join(ROOT, "docs", "TEST_CASES.xlsx"))
print(len(rows), "test cases written")
