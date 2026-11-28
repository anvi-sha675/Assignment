-- =====================================================================
-- Sanchay LOS - Mini Loan Origination System
-- V1: full schema (MySQL 8.0.16+, InnoDB, utf8mb4, CHECK constraints enforced)
-- Kept byte-identical with /sql/schema.sql (verified by SchemaFilesInSyncTest).
-- Money is DECIMAL(15,2) everywhere. FOIR is DECIMAL(9,4).
-- =====================================================================

-- ---------------------------------------------------------------------
-- Reference data
-- ---------------------------------------------------------------------
CREATE TABLE branch (
    branch_code   VARCHAR(10)  NOT NULL,
    branch_name   VARCHAR(100) NOT NULL,
    city          VARCHAR(60)  NOT NULL,
    state         VARCHAR(60)  NOT NULL,
    active        BOOLEAN      NOT NULL DEFAULT TRUE,
    CONSTRAINT pk_branch PRIMARY KEY (branch_code),
    CONSTRAINT chk_branch_code CHECK (branch_code REGEXP '^BR[0-9]{3}$')
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE system_parameter (
    param_key     VARCHAR(60)  NOT NULL,
    param_value   VARCHAR(200) NULL,
    description   VARCHAR(200) NULL,
    updated_at    DATETIME(3)  NULL,
    updated_by    VARCHAR(30)  NULL,
    CONSTRAINT pk_system_parameter PRIMARY KEY (param_key)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- Gap-free, lock-protected number generation (never MAX()+1)
CREATE TABLE sequence_counter (
    seq_name      VARCHAR(60)  NOT NULL,
    next_value    BIGINT       NOT NULL,
    CONSTRAINT pk_sequence_counter PRIMARY KEY (seq_name),
    CONSTRAINT chk_seq_positive CHECK (next_value > 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- Versioned, audited lending rules: one row per product per version
CREATE TABLE product_config (
    config_id            BIGINT        NOT NULL AUTO_INCREMENT,
    product              VARCHAR(12)   NOT NULL,
    version_no           INT           NOT NULL,
    min_amount           DECIMAL(15,2) NOT NULL,
    max_amount           DECIMAL(15,2) NOT NULL,
    min_tenure_months    INT           NOT NULL,
    max_tenure_months    INT           NOT NULL,
    min_monthly_income   DECIMAL(15,2) NOT NULL,
    annual_interest_rate DECIMAL(6,3)  NOT NULL,
    max_foir_percent     DECIMAL(7,4)  NOT NULL,
    co_borrower_allowed  BOOLEAN       NOT NULL,
    min_age_years        INT           NOT NULL,
    max_age_years        INT           NOT NULL,
    effective_from       DATETIME(3)   NOT NULL,
    changed_by           VARCHAR(30)   NOT NULL,
    changed_at           DATETIME(3)   NOT NULL,
    change_reason        VARCHAR(300)  NOT NULL,
    CONSTRAINT pk_product_config PRIMARY KEY (config_id),
    CONSTRAINT uk_product_config_version UNIQUE (product, version_no),
    CONSTRAINT chk_pc_product CHECK (product IN ('PERSONAL', 'EDUCATION')),
    CONSTRAINT chk_pc_amount CHECK (min_amount > 0 AND min_amount <= max_amount),
    CONSTRAINT chk_pc_tenure CHECK (min_tenure_months > 0 AND min_tenure_months <= max_tenure_months),
    CONSTRAINT chk_pc_income CHECK (min_monthly_income > 0),
    CONSTRAINT chk_pc_rate CHECK (annual_interest_rate >= 0 AND annual_interest_rate <= 60),
    CONSTRAINT chk_pc_foir CHECK (max_foir_percent > 0 AND max_foir_percent <= 100),
    CONSTRAINT chk_pc_age CHECK (min_age_years >= 18 AND min_age_years <= max_age_years AND max_age_years <= 100)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- ---------------------------------------------------------------------
-- Users & security audit
-- ---------------------------------------------------------------------
CREATE TABLE app_user (
    user_id               BIGINT       NOT NULL AUTO_INCREMENT,
    user_code             VARCHAR(30)  NOT NULL,
    full_name             VARCHAR(120) NOT NULL,
    password_hash         VARCHAR(100) NOT NULL,
    branch_code           VARCHAR(10)  NULL,
    active                BOOLEAN      NOT NULL DEFAULT TRUE,
    must_change_password  BOOLEAN      NOT NULL DEFAULT TRUE,
    failed_attempts       INT          NOT NULL DEFAULT 0,
    locked_until          DATETIME(3)  NULL,
    last_login_at         DATETIME(3)  NULL,
    password_changed_at   DATETIME(3)  NULL,
    created_at            DATETIME(3)  NOT NULL,
    created_by            VARCHAR(30)  NOT NULL,
    version               INT          NOT NULL DEFAULT 0,
    CONSTRAINT pk_app_user PRIMARY KEY (user_id),
    CONSTRAINT uk_app_user_code UNIQUE (user_code),
    CONSTRAINT fk_app_user_branch FOREIGN KEY (branch_code) REFERENCES branch (branch_code),
    CONSTRAINT chk_user_code CHECK (user_code REGEXP '^[A-Z][A-Z0-9_.-]{2,29}$'),
    CONSTRAINT chk_user_failed CHECK (failed_attempts >= 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE app_user_role (
    user_id   BIGINT      NOT NULL,
    role      VARCHAR(30) NOT NULL,
    CONSTRAINT pk_app_user_role PRIMARY KEY (user_id, role),
    CONSTRAINT fk_user_role_user FOREIGN KEY (user_id) REFERENCES app_user (user_id) ON DELETE CASCADE,
    CONSTRAINT chk_role CHECK (role IN ('LOAN_OFFICER', 'REVIEWER', 'CREDIT_OFFICER',
                                        'DISBURSEMENT_OFFICER', 'AUDITOR', 'ADMIN'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE audit_log (
    audit_id       BIGINT        NOT NULL AUTO_INCREMENT,
    event_type     VARCHAR(40)   NOT NULL,
    user_code      VARCHAR(30)   NULL,
    occurred_at    DATETIME(3)   NOT NULL,
    business_date  DATE          NOT NULL,
    ip_address     VARCHAR(64)   NULL,
    user_agent     VARCHAR(300)  NULL,
    target         VARCHAR(120)  NULL,
    details        VARCHAR(2000) NULL,
    outcome        VARCHAR(12)   NOT NULL,
    CONSTRAINT pk_audit_log PRIMARY KEY (audit_id),
    CONSTRAINT chk_audit_outcome CHECK (outcome IN ('SUCCESS', 'FAILURE'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE INDEX ix_audit_time ON audit_log (occurred_at);
CREATE INDEX ix_audit_type_time ON audit_log (event_type, occurred_at);
CREATE INDEX ix_audit_user_time ON audit_log (user_code, occurred_at);

-- ---------------------------------------------------------------------
-- Customer
-- ---------------------------------------------------------------------
CREATE TABLE customer (
    customer_id     BIGINT        NOT NULL AUTO_INCREMENT,
    customer_code   VARCHAR(12)   NOT NULL,
    full_name       VARCHAR(120)  NOT NULL,
    date_of_birth   DATE          NOT NULL,
    mobile          CHAR(10)      NOT NULL,
    email           VARCHAR(160)  NULL,
    address_line1   VARCHAR(150)  NOT NULL,
    address_line2   VARCHAR(150)  NULL,
    city            VARCHAR(60)   NOT NULL,
    state           VARCHAR(60)   NOT NULL,
    pin_code        CHAR(6)       NOT NULL,
    pan             CHAR(10)      NULL,
    aadhaar_last4   CHAR(4)       NULL,
    aadhaar_enc     VARBINARY(128) NULL,
    aadhaar_hash    CHAR(64)      NULL,
    kyc_status      VARCHAR(12)   NOT NULL DEFAULT 'PENDING',
    created_at      DATETIME(3)   NOT NULL,
    created_by      VARCHAR(30)   NOT NULL,
    updated_at      DATETIME(3)   NULL,
    updated_by      VARCHAR(30)   NULL,
    version         INT           NOT NULL DEFAULT 0,
    CONSTRAINT pk_customer PRIMARY KEY (customer_id),
    CONSTRAINT uk_customer_code UNIQUE (customer_code),
    CONSTRAINT uk_customer_mobile UNIQUE (mobile),
    CONSTRAINT uk_customer_pan UNIQUE (pan),
    CONSTRAINT uk_customer_aadhaar UNIQUE (aadhaar_hash),
    CONSTRAINT chk_customer_mobile CHECK (mobile REGEXP '^[6-9][0-9]{9}$'),
    CONSTRAINT chk_customer_pin CHECK (pin_code REGEXP '^[1-9][0-9]{5}$'),
    CONSTRAINT chk_customer_pan CHECK (pan IS NULL OR REGEXP_LIKE(pan, '^[A-Z]{5}[0-9]{4}[A-Z]$', 'c')),
    CONSTRAINT chk_customer_aadhaar4 CHECK (aadhaar_last4 IS NULL OR aadhaar_last4 REGEXP '^[0-9]{4}$'),
    CONSTRAINT chk_customer_kyc CHECK (kyc_status IN ('PENDING', 'VERIFIED')),
    CONSTRAINT chk_customer_name CHECK (CHAR_LENGTH(TRIM(full_name)) >= 2)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE INDEX ix_customer_name ON customer (full_name);

-- ---------------------------------------------------------------------
-- Loan application
-- ---------------------------------------------------------------------
CREATE TABLE loan_application (
    application_id               BIGINT        NOT NULL AUTO_INCREMENT,
    application_number           VARCHAR(30)   NOT NULL,
    customer_id                  BIGINT        NOT NULL,
    product                      VARCHAR(12)   NOT NULL,
    branch_code                  VARCHAR(10)   NOT NULL,
    branch_name                  VARCHAR(100)  NOT NULL,
    requested_amount             DECIMAL(15,2) NOT NULL,
    tenure_months                INT           NOT NULL,
    monthly_income               DECIMAL(15,2) NOT NULL,
    existing_monthly_obligations DECIMAL(15,2) NOT NULL DEFAULT 0.00,
    co_borrower_name             VARCHAR(120)  NULL,
    co_borrower_relation         VARCHAR(40)   NULL,
    annual_interest_rate         DECIMAL(6,3)  NULL,
    proposed_emi                 DECIMAL(15,2) NULL,
    foir_percentage              DECIMAL(9,4)  NULL,
    eligible                     BOOLEAN       NULL,
    eligibility_reasons          JSON          NULL,
    rule_snapshot                JSON          NULL,
    status                       VARCHAR(20)   NOT NULL DEFAULT 'DRAFT',
    rejection_stage              VARCHAR(20)   NULL,
    created_at                   DATETIME(3)   NOT NULL,
    created_by                   VARCHAR(30)   NOT NULL,
    updated_at                   DATETIME(3)   NULL,
    updated_by                   VARCHAR(30)   NULL,
    submitted_at                 DATETIME(3)   NULL,
    submitted_by                 VARCHAR(30)   NULL,
    decided_at                   DATETIME(3)   NULL,
    reviewer_code                VARCHAR(30)   NULL,
    decision_reason              VARCHAR(500)  NULL,
    credit_approved_by           VARCHAR(30)   NULL,
    credit_approved_at           DATETIME(3)   NULL,
    credit_decision_reason       VARCHAR(500)  NULL,
    approved_amount              DECIMAL(15,2) NULL,
    core_push_attempts           INT           NOT NULL DEFAULT 0,
    core_push_last_error         VARCHAR(1000) NULL,
    core_push_next_attempt_at    DATETIME(3)   NULL,
    version                      INT           NOT NULL DEFAULT 0,
    -- One active application per customer per product (DRAFT / UNDER_REVIEW / APPROVED).
    -- NULL for every other status, and UNIQUE ignores NULLs.
    active_key VARCHAR(40) GENERATED ALWAYS AS (
        CASE WHEN status IN ('DRAFT', 'UNDER_REVIEW', 'APPROVED')
             THEN CONCAT(customer_id, '-', product) END) STORED,
    CONSTRAINT pk_loan_application PRIMARY KEY (application_id),
    CONSTRAINT uk_application_number UNIQUE (application_number),
    CONSTRAINT uk_application_active UNIQUE (active_key),
    CONSTRAINT fk_application_customer FOREIGN KEY (customer_id) REFERENCES customer (customer_id),
    CONSTRAINT fk_application_branch FOREIGN KEY (branch_code) REFERENCES branch (branch_code),
    CONSTRAINT chk_app_product CHECK (product IN ('PERSONAL', 'EDUCATION')),
    CONSTRAINT chk_app_status CHECK (status IN ('DRAFT', 'UNDER_REVIEW', 'APPROVED', 'REJECTED',
                                                'DISBURSED', 'CORE_BANKING_PUSH', 'EXIT')),
    CONSTRAINT chk_app_rejection_stage CHECK (rejection_stage IS NULL
        OR rejection_stage IN ('SUBMISSION', 'UNDER_REVIEW', 'CREDIT_APPROVAL')),
    CONSTRAINT chk_app_amount CHECK (requested_amount > 0),
    CONSTRAINT chk_app_tenure CHECK (tenure_months > 0 AND tenure_months <= 600),
    CONSTRAINT chk_app_income CHECK (monthly_income > 0),
    CONSTRAINT chk_app_obligations CHECK (existing_monthly_obligations >= 0),
    CONSTRAINT chk_app_approved_amount CHECK (approved_amount IS NULL OR approved_amount > 0),
    CONSTRAINT chk_app_emi CHECK (proposed_emi IS NULL OR proposed_emi > 0),
    CONSTRAINT chk_app_foir CHECK (foir_percentage IS NULL OR foir_percentage >= 0),
    CONSTRAINT chk_app_push_attempts CHECK (core_push_attempts >= 0),
    CONSTRAINT chk_app_coborrower CHECK ((co_borrower_name IS NULL AND co_borrower_relation IS NULL)
        OR (co_borrower_name IS NOT NULL AND co_borrower_relation IS NOT NULL)),
    CONSTRAINT chk_app_rejected_reason CHECK (status <> 'REJECTED' OR rejection_stage IS NOT NULL)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE INDEX ix_app_status_submitted ON loan_application (status, submitted_at);
CREATE INDEX ix_app_customer_product_status ON loan_application (customer_id, product, status);
CREATE INDEX ix_app_branch_product ON loan_application (branch_code, product);
CREATE INDEX ix_app_created ON loan_application (created_at);

-- ---------------------------------------------------------------------
-- Disbursement (exactly one per application, globally unique reference)
-- ---------------------------------------------------------------------
CREATE TABLE disbursement (
    disbursement_id  BIGINT        NOT NULL AUTO_INCREMENT,
    application_id   BIGINT        NOT NULL,
    reference        VARCHAR(40)   NOT NULL,
    amount           DECIMAL(15,2) NOT NULL,
    branch_code      VARCHAR(10)   NOT NULL,
    disbursed_at     DATETIME(3)   NOT NULL,
    disbursed_by     VARCHAR(30)   NOT NULL,
    idempotency_key  VARCHAR(80)   NULL,
    CONSTRAINT pk_disbursement PRIMARY KEY (disbursement_id),
    CONSTRAINT uk_disbursement_application UNIQUE (application_id),
    CONSTRAINT uk_disbursement_reference UNIQUE (reference),
    CONSTRAINT uk_disbursement_idempotency UNIQUE (idempotency_key),
    CONSTRAINT fk_disbursement_application FOREIGN KEY (application_id) REFERENCES loan_application (application_id),
    CONSTRAINT fk_disbursement_branch FOREIGN KEY (branch_code) REFERENCES branch (branch_code),
    CONSTRAINT chk_disbursement_amount CHECK (amount > 0),
    CONSTRAINT chk_disbursement_reference CHECK (reference REGEXP '^[A-Z0-9][A-Z0-9-]{5,39}$')
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE INDEX ix_disbursement_date ON disbursement (disbursed_at);

CREATE TABLE idempotency_record (
    idempotency_key  VARCHAR(80)  NOT NULL,
    scope            VARCHAR(30)  NOT NULL,
    user_code        VARCHAR(30)  NOT NULL,
    request_hash     CHAR(64)     NOT NULL,
    resource_id      BIGINT       NOT NULL,
    created_at       DATETIME(3)  NOT NULL,
    CONSTRAINT pk_idempotency_record PRIMARY KEY (idempotency_key),
    CONSTRAINT chk_idem_scope CHECK (scope IN ('DISBURSE'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- ---------------------------------------------------------------------
-- Audit trail of every state change
-- ---------------------------------------------------------------------
CREATE TABLE application_history (
    history_id      BIGINT        NOT NULL AUTO_INCREMENT,
    application_id  BIGINT        NOT NULL,
    action          VARCHAR(30)   NOT NULL,
    old_status      VARCHAR(20)   NULL,
    new_status      VARCHAR(20)   NOT NULL,
    performed_by    VARCHAR(30)   NOT NULL,
    performed_at    DATETIME(3)   NOT NULL,
    remarks         VARCHAR(2000) NULL,
    CONSTRAINT pk_application_history PRIMARY KEY (history_id),
    CONSTRAINT fk_history_application FOREIGN KEY (application_id) REFERENCES loan_application (application_id),
    CONSTRAINT chk_history_action CHECK (action IN ('CREATE', 'EDIT', 'SUBMIT', 'REVIEW_APPROVE', 'REVIEW_REJECT',
        'CREDIT_APPROVE', 'CREDIT_REJECT', 'DISBURSE', 'CORE_PUSH_CLAIM', 'CORE_PUSH_COMPLETE'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE INDEX ix_history_app_time ON application_history (application_id, performed_at);
CREATE INDEX ix_history_time ON application_history (performed_at);

-- ---------------------------------------------------------------------
-- Generated documents (Application Form PDF)
-- ---------------------------------------------------------------------
CREATE TABLE application_document (
    document_id     BIGINT        NOT NULL AUTO_INCREMENT,
    application_id  BIGINT        NOT NULL,
    doc_type        VARCHAR(30)   NOT NULL,
    file_name       VARCHAR(120)  NOT NULL,
    storage_path    VARCHAR(400)  NOT NULL,
    content_type    VARCHAR(60)   NOT NULL,
    size_bytes      BIGINT        NOT NULL,
    sha256          CHAR(64)      NOT NULL,
    created_at      DATETIME(3)   NOT NULL,
    created_by      VARCHAR(30)   NOT NULL,
    CONSTRAINT pk_application_document PRIMARY KEY (document_id),
    CONSTRAINT uk_document_app_type UNIQUE (application_id, doc_type),
    CONSTRAINT fk_document_application FOREIGN KEY (application_id) REFERENCES loan_application (application_id),
    CONSTRAINT chk_document_type CHECK (doc_type IN ('APPLICATION_FORM')),
    CONSTRAINT chk_document_size CHECK (size_bytes > 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- ---------------------------------------------------------------------
-- Alerts raised by the Overdue Review utility (one per application per type)
-- ---------------------------------------------------------------------
CREATE TABLE system_alerts (
    alert_id         BIGINT        NOT NULL AUTO_INCREMENT,
    application_id   BIGINT        NOT NULL,
    alert_type       VARCHAR(30)   NOT NULL,
    alert_date       DATE          NOT NULL,
    details          VARCHAR(500)  NOT NULL,
    created_at       DATETIME(3)   NOT NULL,
    acknowledged_by  VARCHAR(30)   NULL,
    acknowledged_at  DATETIME(3)   NULL,
    CONSTRAINT pk_system_alerts PRIMARY KEY (alert_id),
    CONSTRAINT uk_alert_app_type UNIQUE (application_id, alert_type),
    CONSTRAINT fk_alert_application FOREIGN KEY (application_id) REFERENCES loan_application (application_id),
    CONSTRAINT chk_alert_type CHECK (alert_type IN ('REVIEW_OVERDUE'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE INDEX ix_alert_date ON system_alerts (alert_date);

-- ---------------------------------------------------------------------
-- Background utility run log
-- ---------------------------------------------------------------------
CREATE TABLE utility_run (
    run_id                  BIGINT        NOT NULL AUTO_INCREMENT,
    utility_name            VARCHAR(30)   NOT NULL,
    trigger_type            VARCHAR(12)   NOT NULL,
    started_at              DATETIME(3)   NOT NULL,
    completed_at            DATETIME(3)   NULL,
    result                  VARCHAR(12)   NOT NULL,
    applications_processed  INT           NOT NULL DEFAULT 0,
    alerts_created          INT           NOT NULL DEFAULT 0,
    file_path               VARCHAR(400)  NULL,
    error_message           VARCHAR(2000) NULL,
    triggered_by            VARCHAR(30)   NOT NULL,
    CONSTRAINT pk_utility_run PRIMARY KEY (run_id),
    CONSTRAINT chk_run_utility CHECK (utility_name IN ('OVERDUE_REVIEW', 'CORE_DATA_PUSH')),
    CONSTRAINT chk_run_trigger CHECK (trigger_type IN ('SCHEDULED', 'MANUAL')),
    CONSTRAINT chk_run_result CHECK (result IN ('RUNNING', 'SUCCESS', 'FAILED', 'PARTIAL', 'SKIPPED')),
    CONSTRAINT chk_run_counts CHECK (applications_processed >= 0 AND alerts_created >= 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE INDEX ix_run_utility_started ON utility_run (utility_name, started_at);

-- ---------------------------------------------------------------------
-- Simulated core banking system (target of CoreDataPush)
-- ---------------------------------------------------------------------
CREATE TABLE ng_core_banking (
    core_id                 BIGINT        NOT NULL AUTO_INCREMENT,
    customer_id             BIGINT        NOT NULL,
    customer_code           VARCHAR(12)   NOT NULL,
    application_id          BIGINT        NOT NULL,
    application_number      VARCHAR(30)   NOT NULL,
    customer_name           VARCHAR(120)  NOT NULL,
    address                 VARCHAR(500)  NOT NULL,
    date_of_birth           DATE          NOT NULL,
    kyc_details             VARCHAR(200)  NOT NULL,
    approved_amount         DECIMAL(15,2) NOT NULL,
    disbursed_amount        DECIMAL(15,2) NOT NULL,
    disbursed_date          DATE          NOT NULL,
    disbursement_reference  VARCHAR(40)   NOT NULL,
    pushed_at               DATETIME(3)   NOT NULL,
    CONSTRAINT pk_ng_core_banking PRIMARY KEY (core_id),
    CONSTRAINT uk_core_application UNIQUE (application_id),
    CONSTRAINT uk_core_reference UNIQUE (disbursement_reference),
    CONSTRAINT fk_core_application FOREIGN KEY (application_id) REFERENCES loan_application (application_id),
    CONSTRAINT fk_core_customer FOREIGN KEY (customer_id) REFERENCES customer (customer_id),
    CONSTRAINT chk_core_amounts CHECK (approved_amount > 0 AND disbursed_amount > 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE INDEX ix_core_pushed ON ng_core_banking (pushed_at);
