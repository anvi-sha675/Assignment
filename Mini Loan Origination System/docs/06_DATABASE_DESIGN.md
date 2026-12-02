# 06 — Database design

Source of truth: [`../backend/sql/schema.sql`](../backend/sql/schema.sql), kept
byte-identical with the Flyway migration
`backend/loan-core/src/main/resources/db/migration/V1__schema.sql`. A test,
`ReportDefinitionsTest#schemaFilesInSync`, fails the build if the two drift apart.

The schema is shared by both front ends: the console and the REST API write the same rows
through the same DAOs.

| | |
|---|---|
| Engine | MySQL 8.0.16+ (8.4 tested), InnoDB |
| Character set | `utf8mb4` / `utf8mb4_0900_ai_ci` |
| Money | `DECIMAL(15,2)` |
| FOIR | `DECIMAL(9,4)` |
| Interest rate | `DECIMAL(6,3)` |
| Timestamps | `DATETIME(3)`, session time zone pinned to Asia/Kolkata by the JDBC URL |
| Migrations | Flyway — `V1__schema.sql`, `V2__seed_reference.sql`, `V3__demo_data.sql` (demo profile only) |
| Schemas | `los` (application), `los_verify` (Verification Center, reset per run), `los_test` / `los_web` (tests) |

MySQL 8.0.16 is the floor because it is the first release that **enforces** `CHECK`
constraints instead of parsing and ignoring them. On an older server the schema appears to
load while the integrity guarantees below silently do not exist.

Diagram: [07_ER_DIAGRAM.md](07_ER_DIAGRAM.md) · column detail:
[08_DATA_DICTIONARY.md](08_DATA_DICTIONARY.md).

---

## 1. Tables

| # | Table | Rows represent | Lifecycle |
|---|---|---|---|
| 1 | `branch` | A lending branch | Reference data, seeded in `V2` |
| 2 | `system_parameter` | A runtime setting | Seeded in `V2`, changed by administrators |
| 3 | `sequence_counter` | A named gap-free counter | Incremented under a row lock |
| 4 | `product_config` | One **version** of one product's rules | Append-only; v1 seeded from `los.yml` |
| 5 | `app_user` | An operator account | Created by the bootstrap admin or an administrator |
| 6 | `app_user_role` | One role granted to one user | Child of `app_user`, cascades |
| 7 | `audit_log` | A security-relevant event | Append-only |
| 8 | `customer` | A borrower | Created and edited by loan officers |
| 9 | `loan_application` | An application through its whole life | **The hub** |
| 10 | `disbursement` | The single payout of one application | At most one per application |
| 11 | `idempotency_record` | A completed disbursement request key | Append-only |
| 12 | `application_history` | One state change | Append-only |
| 13 | `application_document` | A generated document | One per application per type |
| 14 | `system_alerts` | An Overdue Review alert | One per application per type |
| 15 | `utility_run` | One execution of a background utility | Append-only |
| 16 | `ng_core_banking` | The simulated core-banking record of a booked loan | One per application |

`loan_application` is the hub: every operational table except `customer`, `app_user` and
`audit_log` hangs off it, which is why one application's timeline, documents, alerts,
payout and core record are all a single indexed lookup away — and why
`GET /api/v1/applications/{id}` can assemble a detail view cheaply.

---

## 2. Design principles applied

### 2.1 Append-only where history matters

`application_history`, `audit_log`, `utility_run`, `idempotency_record` and
`product_config` are never updated or deleted by the application. Correcting a mistake
means adding a row, which is what makes the trail usable as evidence.

### 2.2 A business rule as a generated column

"One active application per customer per product" is a stored generated column with a
unique index, not merely a service check:

```sql
active_key VARCHAR(40) GENERATED ALWAYS AS (
    CASE WHEN status IN ('DRAFT', 'UNDER_REVIEW', 'APPROVED')
         THEN CONCAT(customer_id, '-', product) END) STORED,
CONSTRAINT uk_application_active UNIQUE (active_key)
```

`UNIQUE` ignores `NULL`, so the key exists only while the application is active and
disappears when it becomes `REJECTED`, `DISBURSED`, `CORE_BANKING_PUSH` or `EXIT`. Two
concurrent requests cannot both create an active application for one customer and product:
one gets error 1062, which surfaces as a 409 `ACTIVE_APPLICATION_EXISTS` card in the UI.

### 2.3 Optimistic locking plus row locks

`customer`, `loan_application` and `app_user` carry an `INT version`. A row about to change
is locked with `SELECT … FOR UPDATE`, then updated with a guard:

```sql
UPDATE loan_application
   SET status = ?, version = version + 1, ...
 WHERE application_id = ? AND status = ? AND version = ?
```

Zero affected rows means a concurrent modification: the transaction rolls back and the API
returns **409** `CONCURRENT_MODIFICATION`, which the UI renders as "reload and try again".

### 2.4 Gap-free numbering

Customer codes and application numbers come from `sequence_counter`, read
`FOR UPDATE` and incremented in the same transaction. `MAX(id)+1` is never used, because it
duplicates under concurrency; auto-increment would be safe but could not produce the
branch-and-year-scoped business format.

| Sequence | Produces |
|---|---|
| `CUSTOMER` | `C-000001` |
| `PL/BR001/2026` (per product, branch and calendar year) | `PL/BR001/2026/000123` |

### 2.5 Uniqueness as the final guard

| Unique key | Prevents | Surfaces as |
|---|---|---|
| `uk_customer_mobile` | Two customers with one mobile | 409 `DUPLICATE_MOBILE` with the existing customer in `details` |
| `uk_customer_pan` | Two customers with one PAN | 409 `DUPLICATE_PAN` |
| `uk_customer_aadhaar` | Two customers with one Aadhaar, without decrypting | 409 `DUPLICATE_AADHAAR` |
| `uk_application_number` | Duplicate application numbers | — |
| `uk_application_active` | A second active application | 409 `ACTIVE_APPLICATION_EXISTS` |
| `uk_disbursement_application` | Paying one application twice | 422 `ALREADY_DISBURSED` |
| `uk_disbursement_reference` | Two payouts sharing a reference | 409 `DUPLICATE_REFERENCE` |
| `uk_disbursement_idempotency` | A retry creating a second payout | the original receipt, 200 |
| `uk_alert_app_type` | Duplicate alerts on a re-run | counted as 0 new |
| `uk_document_app_type` | Two Application Forms | 409 `CREDIT_ALREADY_APPROVED` |
| `uk_core_application`, `uk_core_reference` | Double-booking in core banking | idempotent insert |

Every constraint name is mapped in the DAO layer to a domain error with a human message, so
a 1062 never reaches the browser as a raw SQL error.

### 2.6 Encryption and searchability

Aadhaar is stored three ways, deliberately:

| Column | Type | Purpose |
|---|---|---|
| `aadhaar_enc` | `VARBINARY(128)` | AES-256-GCM ciphertext (nonce ‖ ciphertext ‖ tag), key from `KYC_ENC_KEY` |
| `aadhaar_hash` | `CHAR(64)` | HMAC fingerprint — duplicate detection **without decrypting** |
| `aadhaar_last4` | `CHAR(4)` | The only part ever sent to a browser, a PDF or a CSV |

GCM is non-deterministic, which is correct but unsearchable; the fingerprint restores
uniqueness. The key must live as long as the data — changing `KYC_ENC_KEY` makes previously
stored values undecryptable, and there is no rotation mechanism.

### 2.7 Snapshotting the rules

`loan_application` stores `rule_snapshot` (JSON), `annual_interest_rate`, `proposed_emi`,
`foir_percentage`, `eligible` and `eligibility_reasons` (JSON). An application judged under
version 3 of the PERSONAL rules keeps showing version 3 after an administrator publishes
version 4 — which is why the Assessment tab can display the exact rule set used, and why
reports and the Application Form stay truthful about the past.

### 2.7.1 The shape of every write

```mermaid
sequenceDiagram
    participant C as Controller / console
    participant S as Service method
    participant TM as TransactionManager
    participant DB as MySQL
    participant FS as data/ directory

    C->>S: one business operation
    S->>TM: inTransaction(...)
    TM->>DB: setAutoCommit(false)
    TM->>DB: SELECT ... FOR UPDATE
    Note over S,DB: re-validate, run the rules
    TM->>DB: UPDATE ... AND status = ? AND version = ?
    alt 0 rows — someone else changed it first
        TM->>DB: ROLLBACK
        TM-->>C: 409 CONCURRENT_MODIFICATION
    else 1 row
        TM->>DB: INSERT application_history
        opt a PDF is produced
            S->>FS: write a temporary file
        end
        TM->>DB: COMMIT
        TM->>FS: after-commit: atomic move
        TM-->>C: 200 / 201
    end
    Note over TM,FS: any exception → ROLLBACK,<br/>after-rollback deletes the temp file
```

The history row shares the fate of the change it records, and a generated document can
never outlive a rollback.

### 2.8 Transaction boundaries

| Operation | One transaction contains | Locks |
|---|---|---|
| Create customer | duplicate checks, `CUSTOMER` sequence, insert | sequence row |
| Create draft | active-application check, number sequence, insert, history `CREATE` | sequence row; `uk_application_active` backstop |
| Edit draft | lock, version check, guarded update (`status='DRAFT'`), history `EDIT` | application row |
| Submit | lock, rules snapshot, EMI and FOIR, guarded update, history `SUBMIT` | application row |
| Review decision | lock, maker–checker, guarded update, history | application row |
| Credit approval | lock, mark approved, render the PDF to a temp file, document row, history; the file is moved **after commit** | application row |
| Credit rejection | lock, guarded update to `REJECTED`, history | application row |
| Disbursement | idempotency record lock, application lock, insert disbursement, guarded update, history, idempotency insert | idempotency + application rows |
| Core push phase 1 | claim up to 100 `DISBURSED` rows, history `CORE_PUSH_CLAIM` | `FOR UPDATE SKIP LOCKED` |
| Core push phase 2 (per row) | idempotent core insert, verification read, guarded update to `EXIT`, history | application row, `SKIP LOCKED` |
| Overdue alerts | all alert upserts of one run | MySQL `GET_LOCK('overdue_utility', 0)` |
| Product rules change | lock the product's rows, insert the new version, audit row | product rows |
| Business date / schedule change | parameter upsert, audit row | parameter row |

`useAffectedRows=true`, set on the connection by `CoreContext`, makes `INSERT … ON DUPLICATE KEY UPDATE id = id`
report **0** affected rows for an existing row — that is how the utilities count only
genuinely new alerts and core records without `INSERT IGNORE` masking other errors.

---

## 3. Indexing strategy

| Index | Supports |
|---|---|
| `loan_application(status, submitted_at)` | The three queues and the overdue scan |
| `loan_application(customer_id, product, status)` | The active-application check and Customer 360 |
| `loan_application(branch_code, product)` | Branch pipeline reports |
| `loan_application(created_at)` | Recent activity and date-range reports |
| `application_history(application_id, performed_at)` | One application's timeline |
| `application_history(performed_at)` | Dashboard recent activity |
| `disbursement(disbursed_at)` | Disbursement summaries by period |
| `system_alerts(alert_date)` | Alert lists |
| `utility_run(utility_name, started_at)` | The run log per utility |
| `ng_core_banking(pushed_at)` | Core-banking listing and reconciliation |
| `audit_log(occurred_at)`, `(event_type, occurred_at)`, `(user_code, occurred_at)` | The three audit-log filters the UI offers |
| `customer(full_name)` | Name search |

Unique keys double as the lookup indexes for mobile, PAN, Aadhaar fingerprint, application
number and disbursement reference.

---

## 4. `CHECK` constraints

| Table | Constraints |
|---|---|
| `branch` | `branch_code REGEXP '^BR[0-9]{3}$'` |
| `customer` | mobile `^[6-9][0-9]{9}$`; PIN `^[1-9][0-9]{5}$`; PAN `^[A-Z]{5}[0-9]{4}[A-Z]$` (case-sensitive); `aadhaar_last4` four digits; `kyc_status IN ('PENDING','VERIFIED')`; trimmed name ≥ 2 |
| `loan_application` | product; the seven statuses; `rejection_stage` mandatory when `REJECTED`, otherwise one of three stages; amount > 0; tenure 1…600; income > 0; obligations ≥ 0; approved amount, EMI and FOIR constrained when present; push attempts ≥ 0; co-borrower name and relation both or neither |
| `product_config` | product; `0 < min_amount ≤ max_amount`; tenure; income > 0; rate 0…60; FOIR 0…100; `18 ≤ min_age ≤ max_age ≤ 100` |
| `disbursement` | amount > 0; `reference REGEXP '^[A-Z0-9][A-Z0-9-]{5,39}$'` |
| `app_user` | `user_code REGEXP '^[A-Z][A-Z0-9_.-]{2,29}$'`; failed attempts ≥ 0 |
| `app_user_role` | one of the six roles |
| `application_history` | one of the ten actions |
| `utility_run` | utility, trigger and result enums; counts ≥ 0 |
| `audit_log` | `outcome IN ('SUCCESS','FAILURE')` |
| `application_document` | `doc_type IN ('APPLICATION_FORM')`; `size_bytes > 0` |
| `system_alerts` | `alert_type IN ('REVIEW_OVERDUE')` |
| `idempotency_record` | `scope IN ('DISBURSE')` |
| `ng_core_banking` | both amounts > 0 |
| `sequence_counter` | `next_value > 0` |

Enumerations are `VARCHAR` plus a `CHECK` rather than MySQL `ENUM`, so adding a value is a
migration rather than a table rebuild and the allowed set is visible in the DDL.

---

## 5. Migrations

| Version | File | Contents | Applied |
|---|---|---|---|
| `V1` | `db/migration/V1__schema.sql` | The whole schema | always |
| `V2` | `db/migration/V2__seed_reference.sql` | Five branches; four `system_parameter` rows; the `CUSTOMER` sequence | always |
| `V3` | `db/demo/V3__demo_data.sql` | Sample customers and applications | demo profile only |

Deliberately **not** in SQL:

* **Product rules** — `ProductConfigService` seeds version 1 from `los.yml` at startup,
  effective from `2000-01-01` so a back-dated business date still finds rules. One source
  for the defaults, and the seeding is itself a normal, audited version.
* **Users** — the bootstrap `ADMIN` comes from `ADMIN_BOOTSTRAP_PASSWORD` and the demo users
  from `DEMO_USER_PASSWORD`, so no password hash is ever committed.

Migrations are forward-only; there is no down migration.

---

## 6. Capacity and growth

| Table | Growth driver | Note |
|---|---|---|
| `audit_log` | Every sign-in and sensitive action | The fastest-growing table; `details` capped at 2000 characters. Archive by `occurred_at` when it becomes large |
| `application_history` | About seven rows per completed loan | Indexed for both per-application and global reads |
| `utility_run` | One row per non-idle core-push cycle and per overdue run | Idle cycles are deliberately not logged |
| `loan_application`, `customer` | Business volume | — |

Nothing in the design requires partitioning at the scale this system targets.

---

## 7. Backup and restore

All state is in MySQL plus the generated files, so a logical dump is enough:

```bash
mysqldump --single-transaction --routines --triggers los > los.sql
```

A restore needs three things to agree: the dump, the `data/` directory (documents and
exports), and the **same `KYC_ENC_KEY`**. Without the original key the database is usable
but every stored Aadhaar number is undecryptable, so treat the key as part of the backup
set. See [21_DEPLOYMENT_GUIDE.md](21_DEPLOYMENT_GUIDE.md).

`application_history` and `audit_log` are the evidence trail and must be retained as long as
the lending records themselves — archive rather than prune.

Related: [07_ER_DIAGRAM.md](07_ER_DIAGRAM.md) · [08_DATA_DICTIONARY.md](08_DATA_DICTIONARY.md) · [13_BUSINESS_LOGIC.md](13_BUSINESS_LOGIC.md)
