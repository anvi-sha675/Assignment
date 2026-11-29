-- Sanchay LOS - the six management reports.
--
-- This file is the SINGLE SOURCE for report SQL. ReportDao loads it from the
-- classpath at startup and splits it on the marker comments:
--   -- @REPORT <CODE>          starts a report
--   -- @TITLE <text>           display name
--   -- @PARAMS a, b, c         names of the ? placeholders, in order
--   -- @SORT key=expr, ...     whitelisted sort columns (replace {{SORT}})
--   -- @DEFAULT_SORT key DIR   default ordering
-- Every value is bound with PreparedStatement setters; nothing is concatenated.
-- Optional filters use the "(? IS NULL OR col = ?)" pattern (parameter bound twice).


-- @REPORT R1_APPLICATION_REGISTER
-- @TITLE Application register
-- @PARAMS product, product, status, status, branch, branch, from, from, to, to, limit, offset
-- @SORT applicationNumber=la.application_number, customerName=cu.full_name, product=la.product, requestedAmount=la.requested_amount, proposedEmi=la.proposed_emi, status=la.status, submittedAt=la.submitted_at
-- @DEFAULT_SORT submittedAt DESC
SELECT la.application_number                         AS application_number,
       cu.customer_code                              AS customer_code,
       cu.full_name                                  AS customer_name,
       la.product                                    AS product,
       la.branch_code                                AS branch_code,
       la.requested_amount                           AS requested_amount,
       la.proposed_emi                               AS proposed_emi,
       la.status                                     AS status,
       la.submitted_at                               AS submitted_at,
       COUNT(*) OVER ()                              AS total_rows,
       SUM(la.requested_amount) OVER ()              AS total_requested
FROM loan_application la
JOIN customer cu ON cu.customer_id = la.customer_id
WHERE (? IS NULL OR la.product = ?)
  AND (? IS NULL OR la.status = ?)
  AND (? IS NULL OR la.branch_code = ?)
  AND (? IS NULL OR la.submitted_at >= ?)
  AND (? IS NULL OR la.submitted_at < DATE_ADD(?, INTERVAL 1 DAY))
ORDER BY {{SORT}}, la.application_id DESC
LIMIT ? OFFSET ?;


-- @REPORT R2A_PRODUCT_PIPELINE
-- @TITLE Product pipeline (count and value by product and status)
-- @PARAMS
SELECT la.product                 AS product,
       la.status                  AS status,
       COUNT(*)                   AS application_count,
       SUM(la.requested_amount)   AS total_requested
FROM loan_application la
GROUP BY la.product, la.status
ORDER BY la.product,
         FIELD(la.status, 'DRAFT', 'UNDER_REVIEW', 'APPROVED', 'DISBURSED', 'CORE_BANKING_PUSH', 'EXIT', 'REJECTED');


-- @REPORT R2B_BRANCH_PIPELINE
-- @TITLE Branch pipeline (count and value by branch and product)
-- @PARAMS
SELECT b.branch_code               AS branch_code,
       b.branch_name               AS branch_name,
       la.product                  AS product,
       COUNT(*)                    AS application_count,
       SUM(la.requested_amount)    AS total_requested
FROM loan_application la
JOIN branch b ON b.branch_code = la.branch_code
GROUP BY b.branch_code, b.branch_name, la.product
ORDER BY b.branch_code, la.product;


-- @REPORT R3A_DISBURSEMENT_SUMMARY
-- @TITLE Disbursement summary by period
-- @PARAMS granularity, from, to
SELECT CASE ?
           WHEN 'DAILY'   THEN DATE_FORMAT(d.disbursed_at, '%Y-%m-%d')
           WHEN 'MONTHLY' THEN DATE_FORMAT(d.disbursed_at, '%Y-%m')
           ELSE CONCAT('FY',
                       IF(MONTH(d.disbursed_at) >= 4, YEAR(d.disbursed_at), YEAR(d.disbursed_at) - 1), '-',
                       LPAD(MOD(IF(MONTH(d.disbursed_at) >= 4, YEAR(d.disbursed_at), YEAR(d.disbursed_at) - 1) + 1, 100), 2, '0'),
                       ' Q', FLOOR(MOD(MONTH(d.disbursed_at) + 8, 12) / 3) + 1)
       END                         AS period,
       COUNT(*)                    AS disbursement_count,
       SUM(d.amount)               AS total_amount
FROM disbursement d
WHERE d.disbursed_at >= ?
  AND d.disbursed_at < DATE_ADD(?, INTERVAL 1 DAY)
GROUP BY period
ORDER BY period;


-- @REPORT R3B_BRANCH_DISBURSEMENT
-- @TITLE Branch-wise disbursement
-- @PARAMS from, to
SELECT b.branch_code               AS branch_code,
       b.branch_name               AS branch_name,
       COUNT(*)                    AS disbursement_count,
       SUM(d.amount)               AS total_amount
FROM disbursement d
JOIN branch b ON b.branch_code = d.branch_code
WHERE d.disbursed_at >= ?
  AND d.disbursed_at < DATE_ADD(?, INTERVAL 1 DAY)
GROUP BY b.branch_code, b.branch_name
ORDER BY total_amount DESC, b.branch_code;


-- @REPORT R4_OVERDUE_REVIEWS
-- @TITLE Overdue reviews (UNDER_REVIEW for more than the threshold, in calendar days)
-- @PARAMS asOf, asOf, thresholdDays
SELECT la.application_number                        AS application_number,
       cu.customer_code                             AS customer_code,
       cu.full_name                                 AS customer_name,
       la.product                                   AS product,
       la.branch_code                               AS branch_code,
       la.requested_amount                          AS requested_amount,
       la.submitted_at                              AS submitted_at,
       DATEDIFF(?, DATE(la.submitted_at))           AS days_waiting
FROM loan_application la
JOIN customer cu ON cu.customer_id = la.customer_id
WHERE la.status = 'UNDER_REVIEW'
  AND DATEDIFF(?, DATE(la.submitted_at)) > ?
ORDER BY days_waiting DESC, la.submitted_at, la.application_id;


-- @REPORT R5_CUSTOMERS_WITHOUT_DISBURSEMENT
-- @TITLE Customers with applications but no disbursement
-- @PARAMS
SELECT cu.customer_code                                        AS customer_code,
       cu.full_name                                            AS customer_name,
       CONCAT(LEFT(cu.mobile, 2), 'XXXXXX', RIGHT(cu.mobile, 2)) AS mobile_masked,
       COUNT(la.application_id)                                AS application_count,
       SUM(la.requested_amount)                                AS total_requested,
       MAX(la.created_at)                                      AS last_application_at
FROM customer cu
JOIN loan_application la ON la.customer_id = cu.customer_id
WHERE NOT EXISTS (SELECT 1
                  FROM disbursement d
                  JOIN loan_application l2 ON l2.application_id = d.application_id
                  WHERE l2.customer_id = cu.customer_id)
GROUP BY cu.customer_id, cu.customer_code, cu.full_name, cu.mobile
ORDER BY last_application_at DESC, cu.customer_code;


-- @REPORT R6_REPEAT_APPLICANTS
-- @TITLE Repeat applicants (more than one application)
-- @PARAMS
SELECT cu.customer_code                                                         AS customer_code,
       cu.full_name                                                             AS customer_name,
       COUNT(*)                                                                 AS application_count,
       SUM(la.requested_amount)                                                 AS total_requested,
       SUM(CASE WHEN la.status IN ('DISBURSED', 'CORE_BANKING_PUSH', 'EXIT') THEN 1 ELSE 0 END) AS disbursed_count,
       SUM(CASE WHEN la.status = 'REJECTED' THEN 1 ELSE 0 END)                  AS rejected_count
FROM loan_application la
JOIN customer cu ON cu.customer_id = la.customer_id
GROUP BY cu.customer_id, cu.customer_code, cu.full_name
HAVING COUNT(*) > 1
ORDER BY application_count DESC, total_requested DESC, cu.customer_code;
