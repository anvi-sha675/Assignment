# ER diagram

Source of truth: [`backend/sql/schema.sql`](../backend/sql/schema.sql) (identical to Flyway `V1__schema.sql`). Rendered images: [`er-diagram.svg`](er-diagram.svg), [`er-diagram.png`](er-diagram.png).

Legend: **PK** primary key, **FK** foreign key, **UK** unique key, **GEN** stored generated column. CHECK constraints are listed below the diagram.

```mermaid
erDiagram
    branch ||--o{ loan_application : "branch_code"
    branch ||--o{ disbursement : "branch_code"
    branch ||--o{ app_user : "branch_code"
    customer ||--o{ loan_application : "customer_id"
    customer ||--o{ ng_core_banking : "customer_id"
    loan_application ||--o| disbursement : "application_id (UK)"
    loan_application ||--o{ application_history : "application_id"
    loan_application ||--o{ application_document : "application_id"
    loan_application ||--o{ system_alerts : "application_id"
    loan_application ||--o| ng_core_banking : "application_id (UK)"
    app_user ||--o{ app_user_role : "user_id"

    branch {
        varchar branch_code PK
        varchar branch_name
        varchar city
        varchar state
        boolean active
    }
    customer {
        bigint customer_id PK
        varchar customer_code UK "C-000001"
        varchar full_name
        date date_of_birth
        char mobile UK "^[6-9][0-9]{9}$"
        varchar email
        varchar address_line1
        varchar address_line2
        varchar city
        varchar state
        char pin_code
        char pan UK "nullable"
        char aadhaar_last4
        varbinary aadhaar_enc "AES-GCM"
        char aadhaar_hash UK "HMAC"
        varchar kyc_status
        datetime created_at
        varchar created_by
        datetime updated_at
        varchar updated_by
        int version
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
        varchar co_borrower_name
        varchar co_borrower_relation
        decimal annual_interest_rate "6,3 snapshot"
        decimal proposed_emi "15,2"
        decimal foir_percentage "9,4"
        boolean eligible
        json eligibility_reasons
        json rule_snapshot
        varchar status
        varchar rejection_stage
        datetime created_at
        varchar created_by
        datetime submitted_at
        varchar submitted_by
        datetime decided_at
        varchar reviewer_code
        varchar decision_reason
        varchar credit_approved_by
        datetime credit_approved_at
        varchar credit_decision_reason
        decimal approved_amount "15,2"
        int core_push_attempts
        varchar core_push_last_error
        datetime core_push_next_attempt_at
        int version
        varchar active_key UK "GEN STORED"
    }
    disbursement {
        bigint disbursement_id PK
        bigint application_id FK "UK"
        varchar reference UK
        decimal amount "15,2"
        varchar branch_code FK
        datetime disbursed_at
        varchar disbursed_by
        varchar idempotency_key UK
    }
    application_history {
        bigint history_id PK
        bigint application_id FK
        varchar action
        varchar old_status
        varchar new_status
        varchar performed_by
        datetime performed_at
        varchar remarks
    }
    application_document {
        bigint document_id PK
        bigint application_id FK
        varchar doc_type "UK with application_id"
        varchar file_name
        varchar storage_path
        varchar content_type
        bigint size_bytes
        char sha256
        datetime created_at
        varchar created_by
    }
    system_alerts {
        bigint alert_id PK
        bigint application_id FK "UK with alert_type"
        varchar alert_type
        date alert_date
        varchar details
        datetime created_at
        varchar acknowledged_by
        datetime acknowledged_at
    }
    utility_run {
        bigint run_id PK
        varchar utility_name
        varchar trigger_type
        datetime started_at
        datetime completed_at
        varchar result
        int applications_processed
        int alerts_created
        varchar file_path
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
        decimal approved_amount "15,2"
        decimal disbursed_amount "15,2"
        date disbursed_date
        varchar disbursement_reference UK
        datetime pushed_at
    }
    product_config {
        bigint config_id PK
        varchar product "UK with version_no"
        int version_no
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
        varchar change_reason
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
        bigint next_value
    }
    app_user {
        bigint user_id PK
        varchar user_code UK
        varchar full_name
        varchar password_hash "BCrypt 12"
        varchar branch_code FK
        boolean active
        boolean must_change_password
        int failed_attempts
        datetime locked_until
        datetime last_login_at
        int version
    }
    app_user_role {
        bigint user_id PK "FK"
        varchar role PK
    }
    audit_log {
        bigint audit_id PK
        varchar event_type
        varchar user_code
        datetime occurred_at
        date business_date
        varchar ip_address
        varchar user_agent
        varchar target
        varchar details
        varchar outcome
    }
    idempotency_record {
        varchar idempotency_key PK
        varchar scope
        varchar user_code
        char request_hash
        bigint resource_id
        datetime created_at
    }
```

## CHECK constraints (MySQL 8.0.16+ enforces them)

| Table | Constraint |
|---|---|
| `branch` | `branch_code REGEXP '^BR[0-9]{3}$'` |
| `customer` | mobile `^[6-9][0-9]{9}$`; PIN `^[1-9][0-9]{5}$`; PAN `^[A-Z]{5}[0-9]{4}[A-Z]$` (case-sensitive); Aadhaar last 4 digits; `kyc_status IN (PENDING, VERIFIED)`; name length ≥ 2 |
| `loan_application` | product IN (PERSONAL, EDUCATION); status IN the 7 statuses; rejection stage set when REJECTED; amount > 0; tenure 1..600; income > 0; obligations ≥ 0; approved amount > 0; EMI > 0; FOIR ≥ 0; push attempts ≥ 0; co-borrower name and relation both or neither |
| `disbursement` | amount > 0; reference format |
| `product_config` | product; 0 < min ≤ max amount; tenure; income > 0; rate 0..60; FOIR 0..100; 18 ≤ min age ≤ max age ≤ 100 |
| `app_user`, `app_user_role` | user code format; failed attempts ≥ 0; role IN the 6 roles |
| `application_history` | action IN the 10 actions |
| `utility_run` | utility, trigger, result enums; counts ≥ 0 |
| `system_alerts`, `application_document`, `audit_log`, `ng_core_banking`, `idempotency_record` | type / outcome enums; positive sizes and amounts |

## Indexes

`loan_application(status, submitted_at)`, `(customer_id, product, status)`, `(branch_code, product)`, `(created_at)`; `application_history(application_id, performed_at)`, `(performed_at)`; `disbursement(disbursed_at)`; `system_alerts(alert_date)`; `utility_run(utility_name, started_at)`; `ng_core_banking(pushed_at)`; `audit_log(occurred_at)`, `(event_type, occurred_at)`, `(user_code, occurred_at)`; `customer(full_name)`.
