# 08 — Data dictionary

Every column of every table, with its type, nullability, constraint and meaning.
Authoritative DDL: [`../backend/sql/schema.sql`](../backend/sql/schema.sql).

Conventions used throughout:

* `DATETIME(3)` — millisecond precision. Business timestamps come from `BusinessClock.now()`
  (business date + IST wall clock); security timestamps come from `BusinessClock.systemNow()`
  (the real clock).
* `DECIMAL(15,2)` — all money. Never `FLOAT` or `DOUBLE`.
* Enumerated values are `VARCHAR` plus a `CHECK`, so the allowed set is visible in the DDL.
* "Set by" names the service that writes the column.

---

## 1. `branch` — lending branches

| Column | Type | Null | Key / constraint | Meaning |
|---|---|:-:|---|---|
| `branch_code` | `VARCHAR(10)` | no | PK, `REGEXP '^BR[0-9]{3}$'` | Branch identifier, `BR001`…`BR005` |
| `branch_name` | `VARCHAR(100)` | no | | Display name, copied onto applications |
| `city` | `VARCHAR(60)` | no | | |
| `state` | `VARCHAR(60)` | no | | |
| `active` | `BOOLEAN` | no | default `TRUE` | Inactive branches are not offered for new applications |

Seeded by `V2`: `BR001` Mumbai Fort, `BR002` Bengaluru Koramangala, `BR003` New Delhi
Connaught Place, `BR004` Pune Shivajinagar, `BR005` Chennai T Nagar.

---

## 2. `system_parameter` — runtime settings

| Column | Type | Null | Key | Meaning |
|---|---|:-:|---|---|
| `param_key` | `VARCHAR(60)` | no | PK | Setting name |
| `param_value` | `VARCHAR(200)` | yes | | Value as text; `NULL` means "use the default" |
| `description` | `VARCHAR(200)` | yes | | Human explanation, seeded |
| `updated_at` | `DATETIME(3)` | yes | | Last change |
| `updated_by` | `VARCHAR(30)` | yes | | User code that made the change |

| Key | Default | Meaning |
|---|---|---|
| `BUSINESS_DATE` | `NULL` | Business date override, `yyyy-MM-dd`. `NULL` means today in Asia/Kolkata |
| `OVERDUE_RUN_TIME` | `09:00` | Daily IST run time of Overdue Review |
| `OVERDUE_THRESHOLD_DAYS` | `2` | A review waiting **more than** this many calendar days is overdue |
| `CORE_PUSH_INTERVAL_SECONDS` | `15` | Fixed delay between CoreDataPush cycles |

Set by `SystemSettingsService`; every change writes a `BUSINESS_DATE_CHANGE` or
`SCHEDULE_CHANGE` audit row.

---

## 3. `sequence_counter` — gap-free numbering

| Column | Type | Null | Key / constraint | Meaning |
|---|---|:-:|---|---|
| `seq_name` | `VARCHAR(60)` | no | PK | `CUSTOMER`, or `PL/BR001/2026` style keys per product, branch and year |
| `next_value` | `BIGINT` | no | `> 0` | The next number to hand out |

Read with `SELECT … FOR UPDATE` and incremented in the same transaction by `SequenceDao`.
`MAX(id)+1` is never used.

---

## 4. `product_config` — versioned lending rules

| Column | Type | Null | Key / constraint | Meaning |
|---|---|:-:|---|---|
| `config_id` | `BIGINT` | no | PK, auto | |
| `product` | `VARCHAR(12)` | no | `IN ('PERSONAL','EDUCATION')` | |
| `version_no` | `INT` | no | UK with `product` | 1 is seeded from `los.yml`; each edit adds the next |
| `min_amount` | `DECIMAL(15,2)` | no | `> 0`, `≤ max_amount` | Minimum loan amount |
| `max_amount` | `DECIMAL(15,2)` | no | | Maximum loan amount |
| `min_tenure_months` | `INT` | no | `> 0`, `≤ max_tenure_months` | |
| `max_tenure_months` | `INT` | no | | |
| `min_monthly_income` | `DECIMAL(15,2)` | no | `> 0` | Minimum income to qualify |
| `annual_interest_rate` | `DECIMAL(6,3)` | no | `0…60` | Percent per year, used for EMI |
| `max_foir_percent` | `DECIMAL(7,4)` | no | `0 < v ≤ 100` | FOIR cap |
| `co_borrower_allowed` | `BOOLEAN` | no | | `FALSE` for EDUCATION by default |
| `min_age_years` | `INT` | no | `≥ 18`, `≤ max_age_years` | Age on the business date |
| `max_age_years` | `INT` | no | `≤ 100` | |
| `effective_from` | `DATETIME(3)` | no | | Version 1 is effective from `2000-01-01`, so a back-dated business date still finds rules |
| `changed_by` | `VARCHAR(30)` | no | | |
| `changed_at` | `DATETIME(3)` | no | | |
| `change_reason` | `VARCHAR(300)` | no | | Mandatory, 10–300 characters |

Append-only. Set by `ProductConfigService`; each change writes a `CONFIG_CHANGE` audit row.
Seeded defaults: see [20_CONFIGURATION_GUIDE.md](20_CONFIGURATION_GUIDE.md).

---

## 5. `app_user` — operator accounts

| Column | Type | Null | Key / constraint | Meaning |
|---|---|:-:|---|---|
| `user_id` | `BIGINT` | no | PK, auto | |
| `user_code` | `VARCHAR(30)` | no | UK, `REGEXP '^[A-Z][A-Z0-9_.-]{2,29}$'` | Sign-in name, e.g. `LO.ANITA` |
| `full_name` | `VARCHAR(120)` | no | | |
| `password_hash` | `VARCHAR(100)` | no | | BCrypt, cost 12 |
| `branch_code` | `VARCHAR(10)` | yes | FK → `branch` | Posting; `NULL` for head office roles |
| `active` | `BOOLEAN` | no | default `TRUE` | `FALSE` disables sign-in and revokes live sessions |
| `must_change_password` | `BOOLEAN` | no | default `TRUE` | Forces a change at the next sign-in |
| `failed_attempts` | `INT` | no | `≥ 0` | Counted atomically in SQL |
| `locked_until` | `DATETIME(3)` | yes | | Set when the count reaches five; fifteen minutes |
| `last_login_at` | `DATETIME(3)` | yes | | Real clock |
| `password_changed_at` | `DATETIME(3)` | yes | | |
| `created_at` | `DATETIME(3)` | no | | |
| `created_by` | `VARCHAR(30)` | no | | `SYSTEM` for the bootstrap admin and the demo users |
| `version` | `INT` | no | default 0 | Bumped on any administrative change; a live session whose observed version no longer matches is ended |

Set by `UserService`. Every change writes a `USER_CHANGE` audit row.

## 6. `app_user_role` — role grants

| Column | Type | Null | Key / constraint | Meaning |
|---|---|:-:|---|---|
| `user_id` | `BIGINT` | no | PK part, FK → `app_user` `ON DELETE CASCADE` | |
| `role` | `VARCHAR(30)` | no | PK part, `IN ('LOAN_OFFICER','REVIEWER','CREDIT_OFFICER','DISBURSEMENT_OFFICER','AUDITOR','ADMIN')` | |

A user may hold several roles; maker–checker still applies **per person**, so one person
holding both `LOAN_OFFICER` and `REVIEWER` still cannot review their own application.

---

## 7. `audit_log` — security trail

| Column | Type | Null | Key / constraint | Meaning |
|---|---|:-:|---|---|
| `audit_id` | `BIGINT` | no | PK, auto | |
| `event_type` | `VARCHAR(40)` | no | indexed | One of the fifteen event types below |
| `user_code` | `VARCHAR(30)` | yes | indexed | `NULL` when the sign-in failed with an unknown user |
| `occurred_at` | `DATETIME(3)` | no | indexed | **Real** clock, never the business date |
| `business_date` | `DATE` | no | | The business date in force at the time |
| `ip_address` | `VARCHAR(64)` | yes | | From the request in the web build; the host name in the console |
| `user_agent` | `VARCHAR(300)` | yes | | |
| `target` | `VARCHAR(120)` | yes | | What was acted on, e.g. `customer/C-000001` |
| `details` | `VARCHAR(2000)` | yes | | Human description. Never contains a password, a full Aadhaar or a request body |
| `outcome` | `VARCHAR(12)` | no | `IN ('SUCCESS','FAILURE')` | |

Event types: `LOGIN_SUCCESS`, `LOGIN_FAILURE`, `ACCOUNT_LOCKED`, `LOGOUT`,
`PASSWORD_CHANGE`, `CONFIG_CHANGE`, `BUSINESS_DATE_CHANGE`, `SCHEDULE_CHANGE`,
`USER_CHANGE`, `REPORT_EXPORT`, `KYC_REVEAL`, `FAULT_INJECTION`, `UTILITY_MANUAL_RUN`,
`FILE_DOWNLOAD`, `VERIFICATION_RUN`.

Append-only, and the fastest-growing table. Indexed by time, by `(event_type, time)` and
by `(user_code, time)` — the three ways it is filtered.

---

## 8. `customer` — borrowers

| Column | Type | Null | Key / constraint | Meaning |
|---|---|:-:|---|---|
| `customer_id` | `BIGINT` | no | PK, auto | |
| `customer_code` | `VARCHAR(12)` | no | UK | `C-000001`, from the `CUSTOMER` sequence |
| `full_name` | `VARCHAR(120)` | no | trimmed length ≥ 2, indexed | |
| `date_of_birth` | `DATE` | no | must be before the business date | Drives the age rule |
| `mobile` | `CHAR(10)` | no | UK, `REGEXP '^[6-9][0-9]{9}$'` | Indian mobile numbering |
| `email` | `VARCHAR(160)` | yes | | Masked on display |
| `address_line1` | `VARCHAR(150)` | no | | |
| `address_line2` | `VARCHAR(150)` | yes | | |
| `city` | `VARCHAR(60)` | no | | |
| `state` | `VARCHAR(60)` | no | | |
| `pin_code` | `CHAR(6)` | no | `REGEXP '^[1-9][0-9]{5}$'` | |
| `pan` | `CHAR(10)` | yes | UK, `^[A-Z]{5}[0-9]{4}[A-Z]$` case-sensitive | |
| `aadhaar_last4` | `CHAR(4)` | yes | four digits | The only part ever displayed |
| `aadhaar_enc` | `VARBINARY(128)` | yes | | AES-256-GCM ciphertext (nonce + ciphertext + tag) |
| `aadhaar_hash` | `CHAR(64)` | yes | UK | HMAC fingerprint: duplicate detection without decrypting |
| `kyc_status` | `VARCHAR(12)` | no | `IN ('PENDING','VERIFIED')`, default `PENDING` | `VERIFIED` when both PAN and Aadhaar pass their format checks |
| `created_at` / `created_by` | `DATETIME(3)` / `VARCHAR(30)` | no | | |
| `updated_at` / `updated_by` | `DATETIME(3)` / `VARCHAR(30)` | yes | | |
| `version` | `INT` | no | default 0 | Optimistic lock |

Set by `CustomerService`. Aadhaar is validated with the Verhoeff check digit before it is
encrypted. Blank PAN or Aadhaar on an edit means "keep what is stored".

---

## 9. `loan_application` — the hub

### 9.1 Identity and capture

| Column | Type | Null | Key / constraint | Meaning |
|---|---|:-:|---|---|
| `application_id` | `BIGINT` | no | PK, auto | Internal id; a list may be navigated by this number |
| `application_number` | `VARCHAR(30)` | no | UK | `PL/BR001/2026/000123` (`PL` personal, `EL` education) |
| `customer_id` | `BIGINT` | no | FK → `customer`, indexed | |
| `product` | `VARCHAR(12)` | no | `IN ('PERSONAL','EDUCATION')` | |
| `branch_code` | `VARCHAR(10)` | no | FK → `branch`, indexed | |
| `branch_name` | `VARCHAR(100)` | no | | Copied at creation, so a branch rename does not alter old paperwork |
| `requested_amount` | `DECIMAL(15,2)` | no | `> 0` | |
| `tenure_months` | `INT` | no | `1…600` | Whole months only; `12.5` is refused at parse time |
| `monthly_income` | `DECIMAL(15,2)` | no | `> 0` | |
| `existing_monthly_obligations` | `DECIMAL(15,2)` | no | `≥ 0`, default `0.00` | Feeds FOIR |
| `co_borrower_name` | `VARCHAR(120)` | yes | both or neither with relation | |
| `co_borrower_relation` | `VARCHAR(40)` | yes | | `FATHER`, `MOTHER`, `SPOUSE`, `SIBLING`, `GUARDIAN`, `DAUGHTER`, `OTHER` |

### 9.2 Assessment (written at submission)

| Column | Type | Null | Constraint | Meaning |
|---|---|:-:|---|---|
| `annual_interest_rate` | `DECIMAL(6,3)` | yes | | The rate **as of submission**, not the current rate |
| `proposed_emi` | `DECIMAL(15,2)` | yes | `> 0` | Calculated EMI |
| `foir_percentage` | `DECIMAL(9,4)` | yes | `≥ 0` | Stored at four decimals, compared at scale 10 |
| `eligible` | `BOOLEAN` | yes | | Outcome of the whole rule set |
| `eligibility_reasons` | `JSON` | yes | | Every rule result, including **all** failures |
| `rule_snapshot` | `JSON` | yes | | The complete rule version used to judge |

### 9.3 Workflow state

| Column | Type | Null | Constraint | Meaning |
|---|---|:-:|---|---|
| `status` | `VARCHAR(20)` | no | one of the seven statuses, default `DRAFT`, indexed with `submitted_at` | |
| `rejection_stage` | `VARCHAR(20)` | yes | `IN ('SUBMISSION','UNDER_REVIEW','CREDIT_APPROVAL')`, mandatory when `REJECTED` | Where the application died |
| `created_at` / `created_by` | `DATETIME(3)` / `VARCHAR(30)` | no | indexed on `created_at` | The **maker** |
| `updated_at` / `updated_by` | | yes | | Last draft edit |
| `submitted_at` / `submitted_by` | | yes | | Used for days-waiting ageing |
| `decided_at` | `DATETIME(3)` | yes | | Reviewer decision time |
| `reviewer_code` | `VARCHAR(30)` | yes | | The **checker** |
| `decision_reason` | `VARCHAR(500)` | yes | | Reviewer reason; mandatory on rejection, 10+ characters |
| `credit_approved_by` | `VARCHAR(30)` | yes | | The **third** person |
| `credit_approved_at` | `DATETIME(3)` | yes | | Non-null means the Application Form exists |
| `credit_decision_reason` | `VARCHAR(500)` | yes | | |
| `approved_amount` | `DECIMAL(15,2)` | yes | `> 0` | Equals `requested_amount`; disbursement must match it |
| `version` | `INT` | no | default 0 | Optimistic lock, part of every guarded update |

### 9.4 Core-push bookkeeping

| Column | Type | Null | Constraint | Meaning |
|---|---|:-:|---|---|
| `core_push_attempts` | `INT` | no | `≥ 0`, default 0 | Drives the backoff |
| `core_push_last_error` | `VARCHAR(1000)` | yes | | Last failure, visible to administrators |
| `core_push_next_attempt_at` | `DATETIME(3)` | yes | | `15 s × 2^attempts`, capped at 300 s |

### 9.5 The generated key

| Column | Type | Constraint | Meaning |
|---|---|---|---|
| `active_key` | `VARCHAR(40)` stored generated | UK | `customer_id-product` while the status is `DRAFT`, `UNDER_REVIEW` or `APPROVED`; otherwise `NULL`. `UNIQUE` ignores `NULL`, so the database itself enforces one active application per customer per product |

---

## 10. `disbursement` — the single payout

| Column | Type | Null | Key / constraint | Meaning |
|---|---|:-:|---|---|
| `disbursement_id` | `BIGINT` | no | PK, auto | |
| `application_id` | `BIGINT` | no | UK, FK → `loan_application` | Unique: an application can be paid only once |
| `reference` | `VARCHAR(40)` | no | UK, `REGEXP '^[A-Z0-9][A-Z0-9-]{5,39}$'` | `DSB-yyyyMMdd-BR001-XXXXXX`, base32 from `SecureRandom` |
| `amount` | `DECIMAL(15,2)` | no | `> 0` | Always the full `approved_amount` |
| `branch_code` | `VARCHAR(10)` | no | FK → `branch` | |
| `disbursed_at` | `DATETIME(3)` | no | indexed | |
| `disbursed_by` | `VARCHAR(30)` | no | | The **fourth** person |
| `idempotency_key` | `VARCHAR(80)` | yes | UK | A retry with the same key returns the original receipt |

## 11. `idempotency_record`

| Column | Type | Null | Key / constraint | Meaning |
|---|---|:-:|---|---|
| `idempotency_key` | `VARCHAR(80)` | no | PK | Caller-supplied key |
| `scope` | `VARCHAR(30)` | no | `IN ('DISBURSE')` | |
| `user_code` | `VARCHAR(30)` | no | | |
| `request_hash` | `CHAR(64)` | no | | The same key with a different body is refused as `IDEMPOTENCY_KEY_REUSED` |
| `resource_id` | `BIGINT` | no | | The disbursement that was created |
| `created_at` | `DATETIME(3)` | no | | |

---

## 12. `application_history` — the timeline

| Column | Type | Null | Key / constraint | Meaning |
|---|---|:-:|---|---|
| `history_id` | `BIGINT` | no | PK, auto | |
| `application_id` | `BIGINT` | no | FK, indexed with `performed_at` | |
| `action` | `VARCHAR(30)` | no | `IN ('CREATE','EDIT','SUBMIT','REVIEW_APPROVE','REVIEW_REJECT','CREDIT_APPROVE','CREDIT_REJECT','DISBURSE','CORE_PUSH_CLAIM','CORE_PUSH_COMPLETE')` | |
| `old_status` | `VARCHAR(20)` | yes | | `NULL` only for `CREATE` |
| `new_status` | `VARCHAR(20)` | no | | |
| `performed_by` | `VARCHAR(30)` | no | | The real acting user, or `SYSTEM:CORE_DATA_PUSH` |
| `performed_at` | `DATETIME(3)` | no | indexed | Business clock |
| `remarks` | `VARCHAR(2000)` | yes | | Decision reasons and, for an ineligible submission, every failed rule |

Append-only, written inside the same transaction as the state change it records.

## 13. `application_document`

| Column | Type | Null | Key / constraint | Meaning |
|---|---|:-:|---|---|
| `document_id` | `BIGINT` | no | PK, auto | |
| `application_id` | `BIGINT` | no | FK, UK with `doc_type` | |
| `doc_type` | `VARCHAR(30)` | no | `IN ('APPLICATION_FORM')` | |
| `file_name` | `VARCHAR(120)` | no | | e.g. `application-form-PL-BR001-2026-000006.pdf` |
| `storage_path` | `VARCHAR(400)` | no | | Under `LOS_DOCUMENTS_DIR` |
| `content_type` | `VARCHAR(60)` | no | | `application/pdf` |
| `size_bytes` | `BIGINT` | no | `> 0` | |
| `sha256` | `CHAR(64)` | no | | Integrity check for the stored file |
| `created_at` / `created_by` | | no | | |

The row is inserted inside the credit-approval transaction; the file is moved into place by
a post-commit hook and deleted by a post-rollback hook.

## 14. `system_alerts`

| Column | Type | Null | Key / constraint | Meaning |
|---|---|:-:|---|---|
| `alert_id` | `BIGINT` | no | PK, auto | |
| `application_id` | `BIGINT` | no | FK, UK with `alert_type` | One alert per application per type |
| `alert_type` | `VARCHAR(30)` | no | `IN ('REVIEW_OVERDUE')` | |
| `alert_date` | `DATE` | no | indexed | Business date of the run that raised it |
| `details` | `VARCHAR(500)` | no | | Days waiting and the threshold |
| `created_at` | `DATETIME(3)` | no | | |
| `acknowledged_by` | `VARCHAR(30)` | yes | | Reviewer or administrator |
| `acknowledged_at` | `DATETIME(3)` | yes | | |

## 15. `utility_run`

| Column | Type | Null | Key / constraint | Meaning |
|---|---|:-:|---|---|
| `run_id` | `BIGINT` | no | PK, auto | |
| `utility_name` | `VARCHAR(30)` | no | `IN ('OVERDUE_REVIEW','CORE_DATA_PUSH')`, indexed with `started_at` | |
| `trigger_type` | `VARCHAR(12)` | no | `IN ('SCHEDULED','MANUAL')` | "Run now" uses the same code path |
| `started_at` | `DATETIME(3)` | no | | |
| `completed_at` | `DATETIME(3)` | yes | | `NULL` while `RUNNING` |
| `result` | `VARCHAR(12)` | no | `IN ('RUNNING','SUCCESS','FAILED','PARTIAL','SKIPPED')` | `SKIPPED` when another run held the lock |
| `applications_processed` | `INT` | no | `≥ 0` | |
| `alerts_created` | `INT` | no | `≥ 0` | Counts only genuinely new alerts |
| `file_path` | `VARCHAR(400)` | yes | | The CSV written by Overdue Review |
| `error_message` | `VARCHAR(2000)` | yes | | |
| `triggered_by` | `VARCHAR(30)` | no | | A user code, or `SYSTEM` |

Idle CoreDataPush cycles are deliberately not logged, which keeps this table small.

## 16. `ng_core_banking` — simulated core banking

| Column | Type | Null | Key / constraint | Meaning |
|---|---|:-:|---|---|
| `core_id` | `BIGINT` | no | PK, auto | |
| `customer_id` | `BIGINT` | no | FK → `customer` | |
| `customer_code` | `VARCHAR(12)` | no | | Denormalised: the core record must stand alone |
| `application_id` | `BIGINT` | no | UK, FK | One booking per application |
| `application_number` | `VARCHAR(30)` | no | | |
| `customer_name` | `VARCHAR(120)` | no | | |
| `address` | `VARCHAR(500)` | no | | Flattened address |
| `date_of_birth` | `DATE` | no | | |
| `kyc_details` | `VARCHAR(200)` | no | | **Masked** PAN and Aadhaar — the core copy never carries full KYC |
| `approved_amount` | `DECIMAL(15,2)` | no | `> 0` | |
| `disbursed_amount` | `DECIMAL(15,2)` | no | `> 0` | Verified equal to the disbursement before `EXIT` |
| `disbursed_date` | `DATE` | no | | |
| `disbursement_reference` | `VARCHAR(40)` | no | UK | Links back to the payout |
| `pushed_at` | `DATETIME(3)` | no | indexed | |

Written by `CoreDataPushUtility` with `INSERT … ON DUPLICATE KEY UPDATE core_id = core_id`,
so a re-run after a crash cannot duplicate a booking.

---

## 17. Enumerations in one place

| Enumeration | Values |
|---|---|
| `ApplicationStatus` | `DRAFT`, `UNDER_REVIEW`, `APPROVED` (displayed as *Credit Approval*), `REJECTED`, `DISBURSED`, `CORE_BANKING_PUSH`, `EXIT` |
| `Product` | `PERSONAL`, `EDUCATION` |
| `Role` | `LOAN_OFFICER`, `REVIEWER`, `CREDIT_OFFICER`, `DISBURSEMENT_OFFICER`, `AUDITOR`, `ADMIN` |
| `KycStatus` | `PENDING`, `VERIFIED` |
| `RejectionStage` | `SUBMISSION`, `UNDER_REVIEW`, `CREDIT_APPROVAL` |
| `HistoryAction` | `CREATE`, `EDIT`, `SUBMIT`, `REVIEW_APPROVE`, `REVIEW_REJECT`, `CREDIT_APPROVE`, `CREDIT_REJECT`, `DISBURSE`, `CORE_PUSH_CLAIM`, `CORE_PUSH_COMPLETE` |
| `AlertType` | `REVIEW_OVERDUE` |
| `UtilityName` | `OVERDUE_REVIEW`, `CORE_DATA_PUSH` |
| `TriggerType` | `SCHEDULED`, `MANUAL` |
| Rule codes | `AMOUNT_RANGE`, `TENURE_RANGE`, `MIN_INCOME`, `AGE_RANGE`, `FOIR_LIMIT`, `CO_BORROWER` |

Related: [06_DATABASE_DESIGN.md](06_DATABASE_DESIGN.md) · [07_ER_DIAGRAM.md](07_ER_DIAGRAM.md) · [13_BUSINESS_LOGIC.md](13_BUSINESS_LOGIC.md)
