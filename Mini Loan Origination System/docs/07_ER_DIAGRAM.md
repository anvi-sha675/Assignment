# 07 — ER diagram

Source of truth: [`../backend/sql/schema.sql`](../backend/sql/schema.sql) (identical to Flyway
`V1__schema.sql`). Rendered image: [`er-diagram.svg`](er-diagram.svg).
Column-level detail is in [08_DATA_DICTIONARY.md](08_DATA_DICTIONARY.md).

Legend: **PK** primary key · **FK** foreign key · **UK** unique key · **GEN** stored
generated column.

## 1. Relationships

| Parent | Child | Cardinality | Foreign key | Meaning |
|---|---|---|---|---|
| `branch` | `app_user` | 1 : 0..n | `branch_code` | A user may be posted to a branch |
| `branch` | `loan_application` | 1 : 0..n | `branch_code` | Every application is booked at a branch |
| `branch` | `disbursement` | 1 : 0..n | `branch_code` | Every payout is made from a branch |
| `app_user` | `app_user_role` | 1 : 1..n | `user_id` (cascade) | A user holds one or more roles |
| `customer` | `loan_application` | 1 : 0..n | `customer_id` | A customer may apply many times over time, but only once *actively* per product |
| `customer` | `ng_core_banking` | 1 : 0..n | `customer_id` | A customer may hold several booked loans |
| `loan_application` | `disbursement` | 1 : 0..1 | `application_id` **UK** | At most one payout, ever |
| `loan_application` | `application_history` | 1 : 1..n | `application_id` | The timeline; at least the `CREATE` row |
| `loan_application` | `application_document` | 1 : 0..n | `application_id`, unique per `doc_type` | The Application Form |
| `loan_application` | `system_alerts` | 1 : 0..n | `application_id`, unique per `alert_type` | Overdue-review alerts |
| `loan_application` | `ng_core_banking` | 1 : 0..1 | `application_id` **UK** | The booked loan in core banking |
| `product_config` | `loan_application` | logical | `rule_snapshot` JSON | The rule version an application was judged by, copied in rather than referenced, so a later rule change cannot rewrite the past |

Four tables have no foreign keys by design: `system_parameter`, `sequence_counter`,
`audit_log` and `idempotency_record`. The audit log must survive the deletion of anything
it refers to, so it stores user codes and target strings rather than references.

## 2. The diagram

```mermaid
erDiagram
    branch ||--o{ app_user : "branch_code"
    branch ||--o{ loan_application : "branch_code"
    branch ||--o{ disbursement : "branch_code"
    app_user ||--o{ app_user_role : "user_id"
    customer ||--o{ loan_application : "customer_id"
    customer ||--o{ ng_core_banking : "customer_id"
    loan_application ||--o| disbursement : "application_id (UK)"
    loan_application ||--o{ application_history : "application_id"
    loan_application ||--o{ application_document : "application_id"
    loan_application ||--o{ system_alerts : "application_id"
    loan_application ||--o| ng_core_banking : "application_id (UK)"

    branch {
        varchar branch_code PK "BR999"
        varchar branch_name
        varchar city
        varchar state
        boolean active
    }
    app_user {
        bigint user_id PK
        varchar user_code UK "LO.ANITA"
        varchar full_name
        varchar password_hash "BCrypt cost 12"
        varchar branch_code FK
        boolean active
        boolean must_change_password
        int failed_attempts "5 locks the account"
        datetime locked_until "15 minutes"
        datetime last_login_at
        datetime password_changed_at
        datetime created_at
        varchar created_by
        int version "session revocation"
    }
    app_user_role {
        bigint user_id PK "FK, cascade"
        varchar role PK "one of 6"
    }
    customer {
        bigint customer_id PK
        varchar customer_code UK "C-000001"
        varchar full_name
        date date_of_birth
        char mobile UK "10 digits, starts 6-9"
        varchar email
        varchar address_line1
        varchar address_line2
        varchar city
        varchar state
        char pin_code
        char pan UK "nullable, ABCDE1234F"
        char aadhaar_last4 "only part displayed"
        varbinary aadhaar_enc "AES-256-GCM"
        char aadhaar_hash UK "HMAC fingerprint"
        varchar kyc_status "PENDING or VERIFIED"
        datetime created_at
        varchar created_by
        datetime updated_at
        varchar updated_by
        int version "optimistic lock"
    }
    product_config {
        bigint config_id PK
        varchar product "PERSONAL or EDUCATION"
        int version_no UK "with product"
        decimal min_amount
        decimal max_amount
        int min_tenure_months
        int max_tenure_months
        decimal min_monthly_income
        decimal annual_interest_rate
        decimal max_foir_percent
        boolean co_borrower_allowed
        int min_age_years
        int max_age_years
        datetime effective_from
        varchar changed_by
        datetime changed_at
        varchar change_reason "mandatory, 10+ chars"
    }
    loan_application {
        bigint application_id PK
        varchar application_number UK "PL/BR001/2026/000123"
        bigint customer_id FK
        varchar product
        varchar branch_code FK
        varchar branch_name
        decimal requested_amount "15,2"
        int tenure_months
        decimal monthly_income "15,2"
        decimal existing_monthly_obligations "15,2"
        varchar co_borrower_name "with relation or neither"
        varchar co_borrower_relation
        decimal annual_interest_rate "6,3 snapshot"
        decimal proposed_emi "15,2 calculated"
        decimal foir_percentage "9,4 calculated"
        boolean eligible
        json eligibility_reasons "every failed rule"
        json rule_snapshot "rules as of submission"
        varchar status "7 statuses"
        varchar rejection_stage "SUBMISSION / UNDER_REVIEW / CREDIT_APPROVAL"
        datetime created_at
        varchar created_by "the maker"
        datetime updated_at
        varchar updated_by
        datetime submitted_at
        varchar submitted_by
        datetime decided_at
        varchar reviewer_code "the checker"
        varchar decision_reason
        varchar credit_approved_by "third person"
        datetime credit_approved_at
        varchar credit_decision_reason
        decimal approved_amount
        int core_push_attempts
        varchar core_push_last_error
        datetime core_push_next_attempt_at "backoff"
        int version "optimistic lock"
        varchar active_key GEN "UK, 1 active per customer+product"
    }
    disbursement {
        bigint disbursement_id PK
        bigint application_id FK "UK, one payout only"
        varchar reference UK "DSB-yyyyMMdd-BR001-XXXXXX"
        decimal amount "full approved amount"
        varchar branch_code FK
        datetime disbursed_at
        varchar disbursed_by "fourth person"
        varchar idempotency_key UK "no double payment"
    }
    idempotency_record {
        varchar idempotency_key PK
        varchar scope "DISBURSE"
        varchar user_code
        char request_hash "same key, different body is rejected"
        bigint resource_id
        datetime created_at
    }
    application_history {
        bigint history_id PK
        bigint application_id FK
        varchar action "10 actions"
        varchar old_status
        varchar new_status
        varchar performed_by "real acting user or SYSTEM"
        datetime performed_at
        varchar remarks "reasons, failed rules"
    }
    application_document {
        bigint document_id PK
        bigint application_id FK "UK with doc_type"
        varchar doc_type "APPLICATION_FORM"
        varchar file_name
        varchar storage_path
        varchar content_type
        bigint size_bytes
        char sha256 "integrity"
        datetime created_at
        varchar created_by
    }
    system_alerts {
        bigint alert_id PK
        bigint application_id FK "UK with alert_type"
        varchar alert_type "REVIEW_OVERDUE"
        date alert_date
        varchar details
        datetime created_at
        varchar acknowledged_by
        datetime acknowledged_at
    }
    utility_run {
        bigint run_id PK
        varchar utility_name "OVERDUE_REVIEW or CORE_DATA_PUSH"
        varchar trigger_type "SCHEDULED or MANUAL"
        datetime started_at
        datetime completed_at
        varchar result "RUNNING SUCCESS FAILED PARTIAL SKIPPED"
        int applications_processed
        int alerts_created
        varchar file_path "CSV written"
        varchar error_message
        varchar triggered_by
    }
    ng_core_banking {
        bigint core_id PK
        bigint customer_id FK
        varchar customer_code
        bigint application_id FK "UK"
        varchar application_number
        varchar customer_name
        varchar address
        date date_of_birth
        varchar kyc_details "masked"
        decimal approved_amount
        decimal disbursed_amount
        date disbursed_date
        varchar disbursement_reference UK
        datetime pushed_at
    }
    audit_log {
        bigint audit_id PK
        varchar event_type "15 event types"
        varchar user_code
        datetime occurred_at "real clock"
        date business_date
        varchar ip_address
        varchar user_agent
        varchar target
        varchar details "max 2000 chars"
        varchar outcome "SUCCESS or FAILURE"
    }
    system_parameter {
        varchar param_key PK
        varchar param_value
        varchar description
        datetime updated_at
        varchar updated_by
    }
    sequence_counter {
        varchar seq_name PK
        bigint next_value "gap-free, locked"
    }
```

## 3. Reading the diagram

* **`loan_application` is the hub.** Everything operational is a child of it, which is why
  the timeline, the documents, the alerts, the payout and the core-banking record can all
  be fetched for one application with a single indexed lookup.
* **`||--o|` means "at most one".** `disbursement` and `ng_core_banking` both use a unique
  foreign key, so the "paid once, booked once" rule is structural, not procedural.
* **`active_key` is the only generated column.** It exists purely to turn a business rule
  into a unique index. See [06_DATABASE_DESIGN.md](06_DATABASE_DESIGN.md) §2.2.
* **`product_config` is not joined.** The rule version is copied into `rule_snapshot`
  instead, so editing the rules cannot change how a past application reads.

## 4. The three Aadhaar columns

`aadhaar_enc` holds AES-256-GCM ciphertext and cannot be searched, because GCM is
non-deterministic. `aadhaar_hash` is an HMAC fingerprint with a unique key, which detects
duplicates without ever decrypting. `aadhaar_last4` is the only part shown on a screen, a
PDF, a CSV or a core-banking record. Demo seed data carries the last four digits only.

Related: [06_DATABASE_DESIGN.md](06_DATABASE_DESIGN.md) · [08_DATA_DICTIONARY.md](08_DATA_DICTIONARY.md) · the original [ER_DIAGRAM.md](ER_DIAGRAM.md)
