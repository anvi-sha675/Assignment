# 05 — Database design

Source of truth: [`../sql/schema.sql`](../sql/schema.sql), kept byte-identical with the
Flyway migration `loan-core/src/main/resources/db/migration/V1__schema.sql`. A test
(`ReportDefinitionsTest#schemaFilesInSync`) fails the build if the two drift apart.

| | |
|---|---|
| Engine | MySQL 8.0.16+ (8.4 tested), InnoDB |
| Character set | `utf8mb4` / `utf8mb4_0900_ai_ci` |
| Money | `DECIMAL(15,2)` |
| FOIR | `DECIMAL(9,4)` |
| Interest rate | `DECIMAL(6,3)` |
| Timestamps | `DATETIME(3)` (millisecond precision), session time zone pinned to `Asia/Kolkata` by the JDBC URL |
| Migrations | Flyway — `V1__schema.sql`, `V2__seed_reference.sql`, and `V3__demo_data.sql` in the demo profile only |

MySQL 8.0.16 is the minimum because that is the first release that **enforces** `CHECK`
constraints rather than parsing and ignoring them. On an older server the schema appears
to load but the integrity guarantees described below silently do not exist.

## 1. Tables at a glance

| # | Table | Rows represent | Lifecycle |
|---|---|---|---|
| 1 | `branch` | A lending branch | Reference data, seeded in `V2` |
| 2 | `system_parameter` | A runtime setting (business date, schedule, threshold) | Seeded in `V2`, updated by administrators |
| 3 | `sequence_counter` | A named, gap-free counter | Seeded and incremented under a row lock |
| 4 | `product_config` | One **version** of one product's lending rules | Append-only; version 1 seeded from `los.yml` |
| 5 | `app_user` | An operator account | Created by the bootstrap admin or by an administrator |
| 6 | `app_user_role` | One role granted to one user | Child of `app_user`, cascades on delete |
| 7 | `audit_log` | A security-relevant event | Append-only |
| 8 | `customer` | A borrower | Created and edited by loan officers |
| 9 | `loan_application` | A loan application through its whole life | The centre of the model |
| 10 | `disbursement` | The one payout of one application | At most one per application |
| 11 | `idempotency_record` | A completed disbursement request key | Append-only |
| 12 | `application_history` | One state change of one application | Append-only |
| 13 | `application_document` | A generated document (Application Form) | One per application per type |
| 14 | `system_alerts` | An alert raised by Overdue Review | One per application per alert type |
| 15 | `utility_run` | One execution of one background utility | Append-only |
| 16 | `ng_core_banking` | The simulated core banking record of a booked loan | One per application |

Thirteen of these are operational; `branch`, `system_parameter` and `sequence_counter` are
infrastructure. `loan_application` is the hub — every operational table except `customer`,
`app_user` and `audit_log` hangs off it.

## 2. Design principles applied

### 2.1 Append-only where history matters

`application_history`, `audit_log`, `utility_run`, `idempotency_record` and `product_config`
are never updated or deleted by the application. Correcting a mistake means adding a row,
not editing one, which is what makes the trail usable as evidence.

### 2.2 Generated column as a business constraint

"One active application per customer per product" is not merely checked in a service — it
is a stored generated column with a unique index:

```sql
active_key VARCHAR(40) GENERATED ALWAYS AS (
    CASE WHEN status IN ('DRAFT', 'UNDER_REVIEW', 'APPROVED')
         THEN CONCAT(customer_id, '-', product) END) STORED,
CONSTRAINT uk_application_active UNIQUE (active_key)
```

Because `UNIQUE` ignores `NULL`, the key exists only while the application is active and
disappears the moment it becomes `REJECTED`, `DISBURSED`, `CORE_BANKING_PUSH` or `EXIT`.
Two concurrent transactions cannot both create an active application for the same customer
and product: one of them gets error 1062, which the DAO maps to
`ACTIVE_APPLICATION_EXISTS`.

### 2.3 Optimistic locking plus row locks

`customer`, `loan_application` and `app_user` carry an `INT version`. A row that is about
to change is first locked with `SELECT … FOR UPDATE`, then updated with a guard:

```sql
UPDATE loan_application
   SET status = ?, version = version + 1, ...
 WHERE application_id = ? AND status = ? AND version = ?
```

Zero affected rows means a concurrent modification; the transaction rolls back and the
caller is told to reload. The row lock serialises the writers, and the version guard
catches the case where the row changed between a read outside the transaction and the
write inside it.

### 2.4 Gap-free numbering

Customer codes and application numbers come from `sequence_counter`, read with
`SELECT … FOR UPDATE` and incremented in the same transaction. `MAX(id) + 1` is never
used, because under concurrency it produces duplicates.

Sequence names:

| Name | Produces |
|---|---|
| `CUSTOMER` | `C-000001` |
| `PL/BR001/2026` (one per product, branch and calendar year) | `PL/BR001/2026/000123` |

### 2.5 Uniqueness as the final guard

| Unique key | Prevents |
|---|---|
| `uk_customer_mobile` | Two customers with one mobile number |
| `uk_customer_pan` | Two customers with one PAN |
| `uk_customer_aadhaar` (on `aadhaar_hash`) | Two customers with one Aadhaar, without decrypting anything |
| `uk_application_number` | Duplicate application numbers |
| `uk_application_active` | A second active application per customer and product |
| `uk_disbursement_application` | Paying one application twice |
| `uk_disbursement_reference` | Two payouts sharing a reference |
| `uk_disbursement_idempotency` | A retried request creating a second payout |
| `uk_alert_app_type` | Duplicate alerts when the utility re-runs |
| `uk_document_app_type` | Two Application Forms for one application |
| `uk_core_application`, `uk_core_reference` | Double-booking in core banking |

Each of these constraint names is mapped in the DAO layer to a domain error with a human
message, so a 1062 never surfaces as a raw SQL exception.

### 2.6 Encryption and searchability

Aadhaar is stored three ways, deliberately:

| Column | Type | Purpose |
|---|---|---|
| `aadhaar_enc` | `VARBINARY(128)` | AES-256-GCM ciphertext (nonce + ciphertext + tag), key from `KYC_ENC_KEY` |
| `aadhaar_hash` | `CHAR(64)` | HMAC fingerprint — makes duplicate detection possible **without** decrypting |
| `aadhaar_last4` | `CHAR(4)` | The only part ever displayed, and all the seed data carries |

GCM encryption is non-deterministic, which is correct but means the ciphertext cannot be
searched or constrained. The HMAC fingerprint restores uniqueness. Changing
`KYC_ENC_KEY` for an existing database makes previously stored Aadhaar numbers
undecryptable — the key must live as long as the data.

### 2.7 Snapshotting the rules

`loan_application` stores `rule_snapshot` (JSON), `annual_interest_rate`, `proposed_emi`,
`foir_percentage`, `eligible` and `eligibility_reasons` (JSON). An application judged under
version 3 of the PERSONAL rules keeps showing version 3, even after an administrator
publishes version 4. Reports, the Application Form and the audit trail therefore remain
truthful about the past.

### 2.8 Transaction boundaries

Every mutating operation is one transaction, opened and closed by a **service** method —
never by a DAO and never by a front end. The shape is always the same:

```mermaid
sequenceDiagram
    participant S as Service method
    participant TM as TransactionManager
    participant DB as MySQL
    participant FS as File system

    S->>TM: inTransaction(...)
    TM->>DB: setAutoCommit(false)
    TM->>DB: SELECT ... FOR UPDATE (lock the row)
    Note over S,DB: re-validate, apply the rules
    TM->>DB: UPDATE ... WHERE id = ? AND status = ? AND version = ?
    alt 0 rows affected
        TM->>DB: ROLLBACK
        TM-->>S: ConcurrencyException (409)
    else 1 row affected
        TM->>DB: INSERT application_history (same transaction)
        opt a document is generated
            S->>FS: write to a temporary file
        end
        TM->>DB: COMMIT
        TM->>FS: after-commit hook: atomic move into place
        TM-->>S: result
    end
    Note over TM,FS: on any exception: ROLLBACK,<br/>then after-rollback hook deletes the temp file
```

Two properties fall out of this and are worth stating plainly: the history row shares the
fate of the change it records, and a generated file can never outlive a rollback.

| Operation | One transaction contains | Locks held |
|---|---|---|
| Create customer | duplicate checks, `CUSTOMER` sequence, insert | sequence row |
| Create draft | active-application check, number sequence, insert, history `CREATE` | sequence row; `uk_application_active` as backstop |
| Edit draft | lock, version check, guarded update (`status='DRAFT'`), history `EDIT` | application row |
| Submit | lock, rules snapshot, EMI and FOIR, guarded update, history `SUBMIT` | application row |
| Review decision | lock, maker–checker, guarded update, history | application row |
| Credit approval | lock, mark approved, render PDF to a temp file, insert document row, history; the file is moved after commit | application row |
| Credit rejection | lock, guarded update to `REJECTED`, history | application row |
| Disbursement | idempotency record lock, application lock, insert disbursement, guarded update, history, insert idempotency record | idempotency + application rows |
| Core push phase 1 | claim up to 100 `DISBURSED` rows, history `CORE_PUSH_CLAIM` | `FOR UPDATE SKIP LOCKED` |
| Core push phase 2 (per row) | idempotent core insert, verification read, guarded update to `EXIT`, history `CORE_PUSH_COMPLETE` | application row, `SKIP LOCKED` |
| Overdue alerts | every `INSERT … ON DUPLICATE KEY UPDATE` alert of one run | MySQL `GET_LOCK('overdue_utility', 0)` |
| Product rules change | lock the product's rows, insert the new version, insert audit row | product rows |
| Business date / schedule change | parameter upsert, audit row | parameter row |

Isolation is `READ COMMITTED`, set on the pool. `useAffectedRows=true` is set on the connection by `CoreContext`, so
URL so that `INSERT … ON DUPLICATE KEY UPDATE id = id` reports **0** affected rows for an
existing row — that is how the utilities count only genuinely new alerts and core records
without `INSERT IGNORE` masking other errors.

## 3. Indexing strategy

| Index | Supports |
|---|---|
| `loan_application(status, submitted_at)` | The review, credit and disbursement queues, and the overdue scan |
| `loan_application(customer_id, product, status)` | The active-application check and Customer 360 |
| `loan_application(branch_code, product)` | Branch pipeline reports |
| `loan_application(created_at)` | Recent activity and date-range reports |
| `application_history(application_id, performed_at)` | The timeline of one application |
| `application_history(performed_at)` | Recent activity across all applications |
| `disbursement(disbursed_at)` | Disbursement summaries by period |
| `system_alerts(alert_date)` | Alert lists by day |
| `utility_run(utility_name, started_at)` | The run log per utility |
| `ng_core_banking(pushed_at)` | Reconciliation and core-banking listing |
| `audit_log(occurred_at)`, `(event_type, occurred_at)`, `(user_code, occurred_at)` | The three ways the audit log is filtered |
| `customer(full_name)` | Name search |

Unique keys double as indexes for lookups by mobile, PAN, Aadhaar fingerprint,
application number and disbursement reference.

## 4. `CHECK` constraints

| Table | Constraints |
|---|---|
| `branch` | `branch_code REGEXP '^BR[0-9]{3}$'` |
| `customer` | mobile `^[6-9][0-9]{9}$`; PIN `^[1-9][0-9]{5}$`; PAN `^[A-Z]{5}[0-9]{4}[A-Z]$` (case-sensitive); `aadhaar_last4` four digits; `kyc_status IN ('PENDING','VERIFIED')`; trimmed name length ≥ 2 |
| `loan_application` | product in the two products; status in the seven statuses; `rejection_stage` set whenever status is `REJECTED` and otherwise one of three stages; amount > 0; tenure 1…600; income > 0; obligations ≥ 0; `approved_amount` > 0 when present; EMI > 0 when present; FOIR ≥ 0 when present; push attempts ≥ 0; co-borrower name and relation both present or both absent |
| `product_config` | product; `0 < min_amount ≤ max_amount`; `0 < min_tenure ≤ max_tenure`; income > 0; rate 0…60; FOIR 0…100; `18 ≤ min_age ≤ max_age ≤ 100` |
| `disbursement` | amount > 0; `reference REGEXP '^[A-Z0-9][A-Z0-9-]{5,39}$'` |
| `app_user` | `user_code REGEXP '^[A-Z][A-Z0-9_.-]{2,29}$'`; `failed_attempts ≥ 0` |
| `app_user_role` | role in the six roles |
| `application_history` | action in the ten actions |
| `utility_run` | utility, trigger and result enums; counts ≥ 0 |
| `audit_log` | `outcome IN ('SUCCESS','FAILURE')` |
| `application_document` | `doc_type IN ('APPLICATION_FORM')`; `size_bytes > 0` |
| `system_alerts` | `alert_type IN ('REVIEW_OVERDUE')` |
| `idempotency_record` | `scope IN ('DISBURSE')` |
| `ng_core_banking` | `approved_amount > 0 AND disbursed_amount > 0` |
| `sequence_counter` | `next_value > 0` |

Enumerations are `VARCHAR` plus a `CHECK` rather than MySQL `ENUM`, so adding a value is a
migration rather than a table rebuild, and the allowed set is visible in the DDL.

## 5. Migrations

| Version | File | Contents | Applied |
|---|---|---|---|
| `V1` | `db/migration/V1__schema.sql` | The whole schema: sixteen tables, keys, checks, indexes | Always |
| `V2` | `db/migration/V2__seed_reference.sql` | Five branches; four `system_parameter` rows (`BUSINESS_DATE`, `OVERDUE_RUN_TIME`, `OVERDUE_THRESHOLD_DAYS`, `CORE_PUSH_INTERVAL_SECONDS`); the `CUSTOMER` sequence | Always |
| `V3` | `db/demo/V3__demo_data.sql` | Sample customers and applications | Demo profile only (`LOS_PROFILE=demo`) |

Deliberately **not** in SQL:

* **Product rules.** `ProductConfigService` seeds version 1 from `los.yml` at startup,
  effective from `2000-01-01` so that a back-dated business date still finds a rule set.
  One source for the defaults, and the seeding is itself a normal, audited version.
* **Users.** The bootstrap `ADMIN` is created from `ADMIN_BOOTSTRAP_PASSWORD`, and the demo
  users from `DEMO_USER_PASSWORD`, so no password hash is ever committed to the repository.

## 6. Capacity and growth

| Table | Growth driver | Note |
|---|---|---|
| `audit_log` | Every sign-in and every sensitive action | The fastest-growing table. `details` is capped at 2000 characters. Archive by `occurred_at` when it becomes large. |
| `application_history` | Roughly seven rows per completed loan | Indexed for both single-application and global reads |
| `utility_run` | One row per non-idle CoreDataPush cycle and per Overdue Review run | Idle cycles are deliberately not logged, which keeps this table small |
| `loan_application`, `customer` | Business volume | — |

Nothing in the design requires partitioning at the scale this system targets.

## 7. Backup and restore

A logical dump is sufficient, because all state is in MySQL plus the generated files:

```sql
-- back up
mysqldump --single-transaction --routines --triggers los > los.sql
```

Restoring needs three things to match: the dump, the `data/` directory (documents and
exports), and the **same `KYC_ENC_KEY`**. Without the original key, Aadhaar ciphertext in
the restored database cannot be decrypted. See
[18_DEPLOYMENT_GUIDE.md](18_DEPLOYMENT_GUIDE.md).

Related: [06_ER_DIAGRAM.md](06_ER_DIAGRAM.md) · [07_DATA_DICTIONARY.md](07_DATA_DICTIONARY.md) · [08_BUSINESS_LOGIC.md](08_BUSINESS_LOGIC.md)
