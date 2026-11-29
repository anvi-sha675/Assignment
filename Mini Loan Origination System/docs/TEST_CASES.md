# Test case document

85 cases covering the 12 mandatory scenarios, the extra cases from the assignment, every validation rule, security and the UI. All are automated: JUnit 5 + AssertJ (unit), MySQL integration tests (a local MySQL 8: `los_test` and `los_web`, or `LOS_TEST_DB_URL`), MockMvc security tests, Vitest, and Playwright E2E. Status reflects the last full local run on 29 Nov 2026 (core 174 tests, web 30, console 2, frontend 15 unit + 4 E2E, all green). Evidence screenshots are in [`evidence/`](evidence/).

Class names: `ScenarioIntegrationTest`, `UtilitiesIntegrationTest`, `ReportsAndAdminIntegrationTest`, `ServicePathsIntegrationTest` (loan-core), `WebSecurityTest` (loan-web), `e2e/*.spec.ts` (loan-frontend).

| ID | Requirement | Preconditions | Steps | Test data | Expected result | Actual result | Status | Evidence |
|---|---|---|---|---|---|---|---|---|
| TC-001 | S1 / Rules: PERSONAL amount min | Customer age 30 | Create PERSONAL draft, submit | 49,999.99 / 12 m / income 1,00,000 | REJECTED, AMOUNT_RANGE: outside 50,000-5,00,000 | As expected | Pass | ScenarioIntegrationTest#s01_productBoundaries; EligibilityEngineTest#personalAmountBoundaries |
| TC-002 | S1 / Rules: PERSONAL amount min inclusive | Customer age 30 | Create, submit | 50,000.00 / 12 m | UNDER_REVIEW | As expected | Pass | ScenarioIntegrationTest#s01_productBoundaries |
| TC-003 | S1 / Rules: PERSONAL amount max inclusive | Customer age 30 | Create, submit | 5,00,000.00 / 60 m | UNDER_REVIEW | As expected | Pass | ScenarioIntegrationTest#s01_productBoundaries |
| TC-004 | S1 / Rules: PERSONAL amount max | Customer age 30 | Create, submit | 5,00,000.01 / 60 m | REJECTED, AMOUNT_RANGE | As expected | Pass | ScenarioIntegrationTest#s01_productBoundaries |
| TC-005 | S1 / Rules: PERSONAL tenure 11 / 61 | Customer age 30 | Create, submit | 1,00,000 / 11 m and 61 m | REJECTED, TENURE_RANGE only | As expected | Pass | ScenarioIntegrationTest#s01_productBoundaries; EligibilityEngineTest#personalTenureBoundaries |
| TC-006 | S1 / Rules: PERSONAL tenure 12 / 60 | - | Evaluate rules | 12 m, 60 m | TENURE_RANGE pass | As expected | Pass | EligibilityEngineTest#personalTenureBoundaries |
| TC-007 | S1 / Rules: EDUCATION amount 99,999.99 | - | Create EDUCATION, submit | 99,999.99 / 84 m | REJECTED, AMOUNT_RANGE 'outside the EDUCATION range' | As expected | Pass | ScenarioIntegrationTest#s01_productBoundaries |
| TC-008 | S1 / Rules: EDUCATION amount 1,00,000 and 10,00,000 | - | Create, submit | 1,00,000 and 10,00,000 / 84 m | UNDER_REVIEW | As expected | Pass | ScenarioIntegrationTest#s01_productBoundaries; EligibilityEngineTest#educationAmountBoundaries |
| TC-009 | S1 / Rules: EDUCATION amount 10,00,000.01 | - | Create, submit | 10,00,000.01 | REJECTED | As expected | Pass | ScenarioIntegrationTest#s01_productBoundaries |
| TC-010 | S1 / Rules: EDUCATION tenure 11/12/84/85 | - | Evaluate rules | 11, 12, 84, 85 months | 11 and 85 fail, 12 and 84 pass | As expected | Pass | EligibilityEngineTest#educationTenureBoundaries |
| TC-011 | S1 / Rules: EDUCATION min income | - | Create, submit | income 14,999.99 vs 15,000 | 14,999.99 MIN_INCOME fail; 15,000 eligible | As expected | Pass | ScenarioIntegrationTest#s01_productBoundaries; EligibilityEngineTest#minimumIncome |
| TC-012 | S1 / Rules: PERSONAL min income | - | Create, submit | income 19,999.99 vs 20,000 | 19,999.99 fails; 20,000 eligible | As expected | Pass | ScenarioIntegrationTest#s01_productBoundaries; EligibilityEngineTest#minimumIncome |
| TC-013 | S2 / Age 20 | Business date 26 Nov 2026 | Create customer DOB 27 Nov 2005, draft, submit | turns 21 tomorrow | REJECTED, AGE_RANGE 20 years | As expected | Pass | ScenarioIntegrationTest#s02_ages; EligibilityEngineTest#ageBoundaries |
| TC-014 | S2 / Age 21 on birthday | Business date 26 Nov 2026 | DOB 26 Nov 2005 | 21 today | UNDER_REVIEW | As expected | Pass | ScenarioIntegrationTest#s02_ages |
| TC-015 | S2 / Age 60 | Business date 26 Nov 2026 | DOB 27 Nov 1966 | 60, turns 61 tomorrow | UNDER_REVIEW | As expected | Pass | ScenarioIntegrationTest#s02_ages |
| TC-016 | S2 / Age 61 | Business date 26 Nov 2026 | DOB 26 Nov 1965 | 61 today | REJECTED, AGE_RANGE | As expected | Pass | ScenarioIntegrationTest#s02_ages |
| TC-017 | S2 / Future DOB and DOB = today | - | Create customer | 27 Nov 2026, 26 Nov 2026 | 400 validation on dateOfBirth | As expected | Pass | ScenarioIntegrationTest#s02_ages |
| TC-018 | S2 / Leap-year DOB | - | Evaluate age | DOB 29 Feb 2004 on 28 Feb / 1 Mar 2025 | 20 then 21 | As expected | Pass | EligibilityEngineTest#leapYearBirthday |
| TC-019 | S3 / Duplicate mobile with active application | Aarav has UNDER_REVIEW PERSONAL | Create another customer with his mobile | 9876500010 | 409 DUPLICATE_MOBILE naming C-000001, Aarav Sharma and the application; UI card links to both | As expected | Pass | ScenarioIntegrationTest$S03Duplicates#duplicateMobileWithActiveApplication; Playwright e2e/ui-12-duplicate-mobile.png |
| TC-020 | S3 / Second active application same product | Customer has DRAFT PERSONAL | Create another PERSONAL draft | - | 409 ACTIVE_APPLICATION_EXISTS | As expected | Pass | ScenarioIntegrationTest$S03Duplicates#secondActiveApplicationBlocked |
| TC-021 | S3 / DB constraint active_key | Customer has DRAFT PERSONAL | Direct INSERT bypassing the service | - | Duplicate entry on uk_application_active | As expected | Pass | ScenarioIntegrationTest$S03Duplicates#secondActiveApplicationBlocked |
| TC-022 | S3 / New application after REJECTED | Previous application REJECTED | Create new PERSONAL draft | - | Allowed (DRAFT) | As expected | Pass | ScenarioIntegrationTest$S03Duplicates#newApplicationAfterRejectedOrDisbursed |
| TC-023 | S3 / New application after DISBURSED | Previous application DISBURSED | Create new PERSONAL draft | - | Allowed (DRAFT) | As expected | Pass | ScenarioIntegrationTest$S03Duplicates#newApplicationAfterRejectedOrDisbursed |
| TC-024 | S3 / Duplicate PAN | Another customer has the PAN | Create customer | same PAN | 409 DUPLICATE_PAN | As expected | Pass | ServicePathsIntegrationTest#customerUpdates |
| TC-025 | S4 / Worked EMI | - | Submit PERSONAL | 1,00,000 / 12 m / 12% | EMI 8,884.88 | As expected | Pass | ScenarioIntegrationTest#s04_s05_emiAndFoir; EmiFoirCalculatorTest#workedExampleEmi |
| TC-026 | S4 / EMI with zero rate | - | Compute EMI | 1,20,000 / 12 m / 0% | 10,000.00 | As expected | Pass | EmiFoirCalculatorTest#zeroRateIsPrincipalOverTenure |
| TC-027 | S4 / EMI large tenure | - | Compute EMI | 10,00,000 / 84 m / 10% | 16,601.18 | As expected | Pass | EmiFoirCalculatorTest#largeTenureAndAmount |
| TC-028 | S5 / FOIR 46.28% pass | - | Submit | income 30,000, obligations 5,000 | 46.28% UNDER_REVIEW | As expected | Pass | ScenarioIntegrationTest#s04_s05_emiAndFoir |
| TC-029 | S5 / FOIR 52.95% fail | - | Submit | obligations 7,000 | 52.95% REJECTED | As expected | Pass | ScenarioIntegrationTest#s04_s05_emiAndFoir |
| TC-030 | S5 / FOIR exactly 50% | - | Submit | obligations 6,115.12 | 50.00% PASS | As expected | Pass | ScenarioIntegrationTest#s04_s05_emiAndFoir |
| TC-031 | S5 / FOIR 50.0000333% | - | Submit | obligations 6,115.13 | FAIL, message shows 50.0000333% | As expected | Pass | ScenarioIntegrationTest#s04_s05_emiAndFoir; EmiFoirCalculatorTest#foirJustAboveFiftyFailsAtFullPrecision |
| TC-032 | S5 / FOIR 50.01% | - | Submit | obligations 6,118.12 | FAIL 50.01% | As expected | Pass | ScenarioIntegrationTest#s04_s05_emiAndFoir |
| TC-033 | Calc / Amortization schedule | - | Schedule 1,00,000 / 12 / 12% | - | 12 rows, closing 0, interest 6,618.53 | As expected | Pass | EmiFoirCalculatorTest#amortizationScheduleClosesAtZero |
| TC-034 | S6 / State table 7x7 | - | Check every pair | 49 pairs | Allowed pairs pass, others throw | As expected | Pass | ApplicationStatusTest#everyPairMatchesTheTable |
| TC-035 | S6 / DRAFT to APPROVED | DRAFT | Reviewer approves | - | 409 INVALID_STATE_TRANSITION | As expected | Pass | ScenarioIntegrationTest#s06_invalidTransitions |
| TC-036 | S6 / UNDER_REVIEW to DISBURSED | UNDER_REVIEW | Disburse | - | 409 with currentStatus | As expected | Pass | ScenarioIntegrationTest#s06_invalidTransitions; WebSecurityTest#invalidTransitionIs409 |
| TC-037 | S6 / Edit after submit | UNDER_REVIEW | PUT application | - | 409 'only DRAFT applications can be edited' | As expected | Pass | ScenarioIntegrationTest#s06_invalidTransitions |
| TC-038 | S6 / REJECTED is terminal | REJECTED | Approve, reject, submit | - | All throw | As expected | Pass | ScenarioIntegrationTest#s06_invalidTransitions |
| TC-039 | S6 / Human DISBURSED to EXIT / CBP | DISBURSED | Human actor transition | DO / ADMIN | Throws: system-driven | As expected | Pass | ApplicationStatusTest#humansCannotDriveSystemStages |
| TC-040 | S7 / Application Form generated | APPROVED | Submit credit approval | - | PDF exists (%PDF-), application_document row, credit_approved_by set | As expected | Pass | ScenarioIntegrationTest#s07_applicationForm; Playwright e2e/ui-05-application-form-generated.png |
| TC-041 | S7 / Missing form regenerated | Form row exists, file deleted | Download form | - | PDF regenerated | As expected | Pass | ScenarioIntegrationTest#s07_applicationForm |
| TC-042 | S7 / Second credit approval refused | Credit approved | Submit again | - | CREDIT_ALREADY_APPROVED | As expected | Pass | ScenarioIntegrationTest#s07_applicationForm |
| TC-043 | Credit rejection with reason | APPROVED | Credit officer rejects | reason 'no' then valid | 400 then REJECTED at CREDIT_APPROVAL | As expected | Pass | ScenarioIntegrationTest#creditRejection |
| TC-044 | S8 / Duplicate reference | Reference used | Disburse other app with same reference (demo) | DSB-DEMO-DUPLICATE-01 | 409 DUPLICATE_REFERENCE, status unchanged | As expected | Pass | ScenarioIntegrationTest#s08_disbursementGuards |
| TC-045 | S8 / Repeated disbursement | DISBURSED | Disburse again | - | 409 ALREADY_DISBURSED, one row | As expected | Pass | ScenarioIntegrationTest#s08_disbursementGuards |
| TC-046 | S8 / Disburse non-APPROVED | UNDER_REVIEW | Disburse | - | 409 transition error | As expected | Pass | ScenarioIntegrationTest#s08_disbursementGuards |
| TC-047 | S8 / Credit approval pending | APPROVED, not credit approved | Disburse | - | 422 'Credit approval not completed' | As expected | Pass | ScenarioIntegrationTest#s08_disbursementGuards |
| TC-048 | S8 / Amount must equal approved | Credit approved | Disburse 99,999.99 | - | 400 amount | As expected | Pass | ScenarioIntegrationTest#s08_disbursementGuards |
| TC-049 | Concurrency / Two threads disburse | Credit approved | 2 concurrent disburse calls | - | Exactly one succeeds, one row, one history | As expected | Pass | UtilitiesIntegrationTest#concurrentDisbursement |
| TC-050 | Idempotency / Same key retried | Credit approved | Disburse twice with key; 3 concurrent with key | retry-key-0001 | Same reference, one row, replayed=true | As expected | Pass | UtilitiesIntegrationTest#idempotentRetry |
| TC-051 | Idempotency / Key reused for other request | Key used | Disburse other app with same key | - | IDEMPOTENCY_KEY_REUSED | As expected | Pass | ServicePathsIntegrationTest#disbursementPaths |
| TC-052 | Maker-checker / disburser independence | Disburser reviewed the loan | Disburse | - | 403 MAKER_CHECKER_VIOLATION | As expected | Pass | ServicePathsIntegrationTest#disbursementPaths |
| TC-053 | S9 / Rollback disbursement | Fault armed (demo) | Disburse | - | FAULT_INJECTED, status APPROVED, no disbursement, no history; retry succeeds | As expected | Pass | ScenarioIntegrationTest#s09_rollback; Verification S09 |
| TC-054 | S9 / Rollback submission | Fault armed | Submit | - | Status DRAFT, no EMI, no SUBMIT history; retry succeeds | As expected | Pass | ScenarioIntegrationTest#s09_rollback |
| TC-055 | S10 / 2 days not overdue | Submitted 24 Nov, BD 26 Nov | Run Overdue Review | - | No alert, CSV DaysWaiting 2, OverdueFlag No | As expected | Pass | UtilitiesIntegrationTest#s10_overdueBoundary |
| TC-056 | S10 / 3 days overdue | Submitted 23 Nov | Run Overdue Review | - | REVIEW_OVERDUE alert, CSV 3 Yes, status unchanged | As expected | Pass | UtilitiesIntegrationTest#s10_overdueBoundary |
| TC-057 | S10 / Business date override example | Submitted 23 Oct | Set BD 26 Oct, run | - | Overdue alert; file pending_reviews_20261026.csv; audited | As expected | Pass | UtilitiesIntegrationTest#businessDateOverride |
| TC-058 | S11 / Rerun overdue | 2 overdue apps | Run three times | - | 2, 0, 0 new alerts; 2 alert rows | As expected | Pass | UtilitiesIntegrationTest#s11_rerunIsIdempotent |
| TC-059 | S11 / Concurrent overdue runs | 1 overdue app | 4 parallel runs | - | One alert; others SKIPPED | As expected | Pass | UtilitiesIntegrationTest#overdueConcurrencyGuard |
| TC-060 | S11 / CoreDataPush rerun | 1 disbursed | Run twice | - | Pushed once, EXIT, 1 core row; idle cycle not logged | As expected | Pass | UtilitiesIntegrationTest#corePushHappyPathAndRerun |
| TC-061 | Core push crash after claim | Status CORE_BANKING_PUSH, no core row | Run cycle | - | Pushed, EXIT | As expected | Pass | UtilitiesIntegrationTest#crashAfterClaim |
| TC-062 | Core push crash after core insert | Core row committed, status CBP | Run cycle | - | Recovered, EXIT, no duplicate, reconciliation healthy | As expected | Pass | UtilitiesIntegrationTest#crashAfterCoreInsert |
| TC-063 | S12 / Persistence after restart | Data, alerts, runs exist | Close and reopen the core (container restart in CI) | - | Counts unchanged, status EXIT | As expected | Pass | UtilitiesIntegrationTest#s12_persistenceAcrossRestart; CI e2e job |
| TC-064 | Missing rejection reason | UNDER_REVIEW | Reject with null / blank / 'too short' | - | 400 field 'reason', status unchanged | As expected | Pass | ScenarioIntegrationTest#missingRejectionReason; WebSecurityTest#missingRejectionReasonIs400WithFieldError |
| TC-065 | EDUCATION with co-borrower | - | Submit EDUCATION with co-borrower | FATHER | REJECTED 'Co-borrower not allowed for EDUCATION' | As expected | Pass | ScenarioIntegrationTest#educationCoBorrower |
| TC-066 | Maker cannot review | Submitted by LO.TEST | LO.TEST (also reviewer) approves | - | 403 MAKER_CHECKER_VIOLATION | As expected | Pass | ScenarioIntegrationTest#makerChecker; WebSecurityTest#makerCannotReviewOwnApplication |
| TC-067 | Rule snapshot isolation | Submitted at 12% | Change rate to 15.5% | - | Old app keeps 12%, new uses 15.5%, change audited | As expected | Pass | ScenarioIntegrationTest#snapshotIsolation |
| TC-068 | Strict tenure / amount input | - | Parse '12.5', '12a', '-12'; JSON tenure 12.5 | - | All rejected (400) | As expected | Pass | ScenarioIntegrationTest#strictParsing; WebSecurityTest#fractionalTenureIs400NotTruncated |
| TC-069 | Reports R1 filters, totals, pagination | Fixtures | Run R1 with filters and sort | - | 4 rows, total 4,30,000; whitelisted ORDER BY | As expected | Pass | ReportsAndAdminIntegrationTest#r1 |
| TC-070 | Reports R2-R6 aggregates | Fixtures | Run R2a, R2b, R3a (daily/FY quarter), R3b, R4, R5, R6 | - | Correct counts, NOT EXISTS, HAVING | As expected | Pass | ReportsAndAdminIntegrationTest#aggregates |
| TC-071 | Report exports | Fixtures | Export CSV and XLSX | - | BOM, Indian amounts, TOTAL row, audit rows | As expected | Pass | ReportsAndAdminIntegrationTest#exports |
| TC-072 | Product rules validation | - | min > max, short reason, non-admin | - | 400 / 403; valid change creates v2 with diff | As expected | Pass | ReportsAndAdminIntegrationTest#productConfig |
| TC-073 | Login lockout | User exists | 5 bad passwords | - | Locked 15 min; audit ACCOUNT_LOCKED | As expected | Pass | ReportsAndAdminIntegrationTest#usersAndLockout |
| TC-074 | Forced password change | Bootstrap / reset user | Sign in | - | mustChangePassword true until changed | As expected | Pass | ReportsAndAdminIntegrationTest#usersAndLockout |
| TC-075 | KYC encryption and reveal | Customer exists | Read DB, reveal as auditor / LO | - | Ciphertext 40 bytes; auditor sees full, LO 403; audited | As expected | Pass | ReportsAndAdminIntegrationTest#customerSearchAndKyc |
| TC-076 | Customer search | Customer exists | Search by code, partial name, mobile prefix | - | Found each way | As expected | Pass | ReportsAndAdminIntegrationTest#customerSearchAndKyc |
| TC-077 | CSRF protection | Signed in | POST without X-XSRF-TOKEN | - | 403 CSRF_REJECTED | As expected | Pass | WebSecurityTest#postWithoutCsrfIsRejected |
| TC-078 | Role access matrix | - | 14 role/endpoint combinations | - | 200 / 403 as designed | As expected | Pass | WebSecurityTest#roleMatrix |
| TC-079 | Security headers | - | GET any page | - | CSP frame-ancestors 'none', nosniff, DENY, X-Trace-Id | As expected | Pass | WebSecurityTest#securityHeaders |
| TC-080 | Path traversal on CSV download | - | GET exports/..%2F..%2Fpom.xml | - | 4xx; only whitelisted names served | As expected | Pass | WebSecurityTest#exportPathTraversalIsRejected |
| TC-081 | Indian number format | - | Format 0, 999.99, 1,000, 1,00,000, 12,34,56,789, negatives | - | Lakh/crore grouping | As expected | Pass | IndianCurrencyFormatterTest; format.test.ts |
| TC-082 | Layering and clock rules | - | ArchUnit | - | No violations | As expected | Pass | ArchitectureTest |
| TC-083 | E2E happy path (5 roles) | Demo stack | Wizard, submit, approve, credit approve, disburse, core push | - | EXIT, receipt, reconciliation clean | As expected | Pass | Playwright e2e/happy-path.spec.ts; ui-01..ui-10 |
| TC-084 | E2E rejection at submission | Demo stack | Submit Diya's draft (age 20) | - | Rejection panel lists AGE_RANGE | As expected | Pass | Playwright e2e/rejection-and-tour.spec.ts; ui-11 |
| TC-085 | Verification Center | Demo stack, ADMIN | Run all scenarios | - | 14 / 14 pass, evidence HTML written | As expected | Pass | VerificationRunnerTest (S01-S14); Playwright e2e/ui-17-verification-center.png |
