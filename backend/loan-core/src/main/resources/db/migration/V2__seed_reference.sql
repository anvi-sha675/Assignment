-- =====================================================================
-- V2: reference data required in every environment.
-- Product rules are NOT seeded here: ProductConfigService seeds version 1
-- of each product from the defaults in los.yml (los.products.*) on first start.
-- Users are NOT seeded here: the bootstrap ADMIN password comes from the
-- ADMIN_BOOTSTRAP_PASSWORD environment variable.
-- =====================================================================

INSERT INTO branch (branch_code, branch_name, city, state, active) VALUES
    ('BR001', 'Mumbai Fort',               'Mumbai',    'Maharashtra', TRUE),
    ('BR002', 'Bengaluru Koramangala',     'Bengaluru', 'Karnataka',   TRUE),
    ('BR003', 'New Delhi Connaught Place', 'New Delhi', 'Delhi',       TRUE),
    ('BR004', 'Pune Shivajinagar',         'Pune',      'Maharashtra', TRUE),
    ('BR005', 'Chennai T Nagar',           'Chennai',   'Tamil Nadu',  TRUE);

INSERT INTO system_parameter (param_key, param_value, description) VALUES
    ('BUSINESS_DATE',              NULL,    'Business date override (yyyy-MM-dd). NULL = today in Asia/Kolkata'),
    ('OVERDUE_RUN_TIME',           '09:00', 'Daily run time (HH:mm, IST) of the Overdue Review utility'),
    ('OVERDUE_THRESHOLD_DAYS',     '2',     'Reviews waiting MORE than this many calendar days are overdue'),
    ('CORE_PUSH_INTERVAL_SECONDS', '15',    'Fixed delay between CoreDataPush cycles');

INSERT INTO sequence_counter (seq_name, next_value) VALUES
    ('CUSTOMER', 1);
