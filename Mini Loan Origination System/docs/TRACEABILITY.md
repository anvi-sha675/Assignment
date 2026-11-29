# Requirements traceability matrix

Each requirement from the two assignment PDFs (Assignment 1 Lending, Campus Session) maps to the code that implements it, the screen or endpoint that exposes it, and the test cases that prove it ([TEST_CASES.md](TEST_CASES.md)).

| # | Requirement (source) | Implementation | Endpoint / screen | Tests |
|---|---|---|---|---|
| R01 | Capture customers; search by ID, name, mobile (both) | `CustomerService`, `CustomerDao.search` | `POST/GET /customers`, Customers page, console 1 | TC-076 |
| R02 | Mobile exactly 10 digits, unique (both) | `CustomerService.MOBILE`, `uk_customer_mobile`, `chk_customer_mobile` | Customer drawer (Zod) | TC-019, TC-075 |
| R03 | Address + KYC for core banking (session) | `customer` columns, `KycCrypto`, `PiiMasker` | Customer 360, KYC reveal | TC-075 |
| R04 | Create DRAFT application with product, amount, tenure, income, obligations (both) | `ApplicationService.createDraft` | Wizard, `POST /applications`, console 2 | TC-002, TC-083 |
| R05 | Edit only in DRAFT (both) | `ApplicationService.updateDraft`, guarded `updateDraft` SQL | Edit drawer, `PUT /applications/{id}` | TC-037 |
| R06 | Show application details and full history (both) | `HistoryDao`, `ApplicationController.history` | Detail page tabs, console 2.4 | TC-010 (history), TC-083 |
| R07 | Submit: calculate EMI and FOIR, evaluate all rules, one transaction (both) | `ApplicationService.submit`, `EligibilityEngine`, `Rules` | Submit modal | TC-025..TC-032 |
| R08 | Eligible → UNDER_REVIEW; ineligible → REJECTED with all reasons (both) | `submit`, `eligibility_reasons` JSON | Rejection panel | TC-001..TC-016, TC-084 |
| R09 | Reviewer approve / reject; reject needs a reason (both) | `ReviewService` | Review queue, `POST /review` | TC-064, TC-066 |
| R10 | Approval retains amount and tenure (assignment) | `approved_amount = requested_amount` | Detail page | TC-083 (history test) |
| R11 | CREDIT APPROVAL stage, Application Form on submission, credit rejection (session) | `CreditApprovalService`, `ApplicationFormService`, `PdfWriter` | Credit queue, Documents tab, print view | TC-040..TC-043 |
| R12 | Simulated disbursement once, unique reference, full approved amount, one transaction (both) | `DisbursementService`, `uk_disbursement_*` | Disburse modal, receipt | TC-044..TC-052 |
| R13 | Reject duplicate reference, repeated disbursement, non-APPROVED (both) | explicit checks + constraint mapping | 409 problem+json | TC-044..TC-046 |
| R14 | Confirmation receipt (assignment) | `DisbursementService.receipt/receiptPdf` | Receipt page, `receipt.pdf` | TC-083 |
| R15 | Product rules PERSONAL / EDUCATION, configurable (both) | `product_config`, `ProductConfigService`, `los.yml` defaults | Admin → Product rules | TC-001..TC-012, TC-067, TC-072 |
| R16 | Age 21-60 on business date (both) | `AgeRule`, `BusinessClock` | Rule checklist | TC-013..TC-018 |
| R17 | One active application per customer per product (both) | service check + `active_key` STORED + UNIQUE | 409 card | TC-020..TC-023 |
| R18 | Duplicate mobile with active application handled explicitly (both) | `CustomerService.duplicateMobile` | Duplicate card | TC-019 |
| R19 | Co-borrower not allowed for EDUCATION (both) | `CoBorrowerRule` | Wizard checklist | TC-065 |
| R20 | EMI formula, BigDecimal, rounding (both) | `EmiCalculator` | Calculator panel | TC-025..TC-027, TC-033 |
| R21 | FOIR ≤ 50% (both) | `FoirCalculator`, `FoirRule` | FOIR gauge | TC-028..TC-032 |
| R22 | Store inputs and results used at submission (assignment) | `rule_snapshot`, `annual_interest_rate`, `proposed_emi`, `foir_percentage` | Assessment tab (snapshot JSON) | TC-067 |
| R23 | Configurable business date (both) | `BusinessClock`, `SystemSettingsService` | Top-bar badge, Admin → Business date, console 8 | TC-057 |
| R24 | Transactions with rollback (both) | `TransactionManager` | — | TC-053, TC-054 |
| R25 | History row for every state change (both) | `HistoryDao.insert` in every service | History tab | TC-083 |
| R26 | Controlled transaction failure demo (both) | `FaultInjector` (demo profile) | Admin → Fault injection, console 9.1 | TC-053, TC-054 |
| R27 | Overdue Review utility on ScheduledExecutorService, daily (both) | `UtilitySchedulerManager`, `OverdueReviewUtility` | Utilities page | TC-055..TC-059 |
| R28 | Same logic for scheduled and Run Now (both) | both call `OverdueReviewUtility.run` | Run utility now | TC-058 |
| R29 | > 2 days overdue, one alert per application, no status change (both) | `daysWaiting`, `UNIQUE(application_id, alert_type)` | Alerts tab | TC-055, TC-056 |
| R30 | CSV of pending reviews (both) | `CsvWriter.writeAtomically` | Utilities → CSV exports | TC-055 |
| R31 | utility_run log (both) | `UtilityRunDao` | Run history | TC-058 |
| R32 | CoreDataPush to NG_CORE_BANKING, CORE_BANKING_PUSH → EXIT (session) | `CoreDataPushUtility` (two-phase) | Core banking page | TC-060..TC-062 |
| R33 | No missed records, no duplicates on rerun (session) | idempotent insert + verify, `uk_core_application` | Reconciliation panel | TC-060, TC-062 |
| R34 | Six tables + NG_CORE_BANKING with keys and constraints (both) | `V1__schema.sql`, `sql/schema.sql` | ER diagram | TC-021, `ReportDefinitionsTest#schemaFilesInSync` |
| R35 | Six SQL reports, parameterised, joins / aggregation / HAVING / NOT EXISTS (both) | `sql/reports.sql`, `ReportDao`, `ReportService` | Reports page, View SQL, console 6 | TC-069..TC-071 |
| R36 | Persistence across restart (both) | MySQL + named volumes | — | TC-063 |
| R37 | Console application (session) | `loan-console` | menus 1-9 | `TablePrinterTest`; manual demo script |
| R38 | Web UI (session, 10 marks) | `loan-frontend` | all screens | TC-083..TC-085, screenshots |
| R39 | Java design: classes, encapsulation, collections, exceptions, dates, BigDecimal, file handling (both) | `model`, `EnumMap/EnumSet`, records, custom exceptions, `CsvWriter`, `PdfWriter` | — | `ArchitectureTest`, unit tests |
| R40 | Verification evidence and test case document (both) | `VerificationRunner`, `docs/evidence`, this folder | Verification Center | TC-085 |
| R41 | Design document, ER diagram (both) | `DESIGN.md/.pdf`, `ER_DIAGRAM.md`, `er-diagram.svg/png` | — | — |
| R42 | Demonstration / PPT (both) | `docs/presentation/Mini_LOS_Demo.pptx` (speaker notes) | — | — |
| R43 | Security: RBAC, maker-checker, CSRF, headers, lockout (brief) | `SecurityConfig`, `Access`, `UserService` | Login, Admin → Users, Audit log | TC-066, TC-073, TC-074, TC-077..TC-080 |
| R44 | Indian number format everywhere (brief) | `IndianCurrencyFormatter`, `format.ts`, XLSX number format | all screens, CSV, PDF | TC-081 |
