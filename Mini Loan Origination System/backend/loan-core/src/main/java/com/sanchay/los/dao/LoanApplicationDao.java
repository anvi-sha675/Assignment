package com.sanchay.los.dao;

import com.sanchay.los.model.ApplicationStatus;
import com.sanchay.los.model.LoanApplication;
import com.sanchay.los.model.PageResult;
import com.sanchay.los.model.Product;
import com.sanchay.los.model.RejectionStage;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * loan_application. Every status change is a guarded UPDATE:
 * {@code ... SET status = ?, version = version + 1 WHERE application_id = ? AND status = ? AND version = ?}.
 * Zero affected rows means a concurrent modification and the caller rolls back.
 */
public class LoanApplicationDao {

    static final RowMapper<LoanApplication> MAPPER = rs -> {
        LoanApplication a = new LoanApplication();
        a.setApplicationId(rs.getLong("application_id"));
        a.setApplicationNumber(rs.getString("application_number"));
        a.setCustomerId(rs.getLong("customer_id"));
        a.setCustomerCode(rs.getString("customer_code"));
        a.setCustomerName(rs.getString("customer_name"));
        a.setProduct(Product.valueOf(rs.getString("product")));
        a.setBranchCode(rs.getString("branch_code"));
        a.setBranchName(rs.getString("branch_name"));
        a.setRequestedAmount(rs.getBigDecimal("requested_amount"));
        a.setTenureMonths(rs.getInt("tenure_months"));
        a.setMonthlyIncome(rs.getBigDecimal("monthly_income"));
        a.setExistingMonthlyObligations(rs.getBigDecimal("existing_monthly_obligations"));
        a.setCoBorrowerName(rs.getString("co_borrower_name"));
        a.setCoBorrowerRelation(rs.getString("co_borrower_relation"));
        a.setAnnualInterestRate(rs.getBigDecimal("annual_interest_rate"));
        a.setProposedEmi(rs.getBigDecimal("proposed_emi"));
        a.setFoirPercentage(rs.getBigDecimal("foir_percentage"));
        a.setEligible(Jdbc.nullableBoolean(rs, "eligible"));
        a.setEligibilityReasonsJson(rs.getString("eligibility_reasons"));
        a.setRuleSnapshotJson(rs.getString("rule_snapshot"));
        a.setStatus(ApplicationStatus.valueOf(rs.getString("status")));
        a.setRejectionStage(Jdbc.enumOrNull(rs, "rejection_stage", RejectionStage.class));
        a.setCreatedAt(Jdbc.localDateTime(rs, "created_at"));
        a.setCreatedBy(rs.getString("created_by"));
        a.setUpdatedAt(Jdbc.localDateTime(rs, "updated_at"));
        a.setUpdatedBy(rs.getString("updated_by"));
        a.setSubmittedAt(Jdbc.localDateTime(rs, "submitted_at"));
        a.setSubmittedBy(rs.getString("submitted_by"));
        a.setDecidedAt(Jdbc.localDateTime(rs, "decided_at"));
        a.setReviewerCode(rs.getString("reviewer_code"));
        a.setDecisionReason(rs.getString("decision_reason"));
        a.setCreditApprovedBy(rs.getString("credit_approved_by"));
        a.setCreditApprovedAt(Jdbc.localDateTime(rs, "credit_approved_at"));
        a.setCreditDecisionReason(rs.getString("credit_decision_reason"));
        a.setApprovedAmount(rs.getBigDecimal("approved_amount"));
        a.setCorePushAttempts(rs.getInt("core_push_attempts"));
        a.setCorePushLastError(rs.getString("core_push_last_error"));
        a.setCorePushNextAttemptAt(Jdbc.localDateTime(rs, "core_push_next_attempt_at"));
        a.setVersion(rs.getInt("version"));
        return a;
    };

    private static final String SELECT = """
            SELECT la.*, cu.customer_code, cu.full_name AS customer_name
            FROM loan_application la
            JOIN customer cu ON cu.customer_id = la.customer_id
            """;

    /** Sort keys accepted from clients mapped to SQL expressions (whitelist; never concatenated raw). */
    private static final Map<String, String> SORTS = Map.of(
            "applicationNumber", "la.application_number",
            "customer", "cu.full_name",
            "amount", "la.requested_amount",
            "status", "la.status",
            "createdAt", "la.created_at",
            "submittedAt", "la.submitted_at",
            "product", "la.product");

    /** List filter. Any field may be null. */
    public record Filter(Product product, List<ApplicationStatus> statuses, String branchCode, Long customerId,
                         String query, LocalDate from, LocalDate to, String createdBy, String sort, boolean desc) {
    }

    public long insert(Connection c, LoanApplication a) throws SQLException {
        return Jdbc.insert(c, """
                INSERT INTO loan_application (application_number, customer_id, product, branch_code, branch_name,
                    requested_amount, tenure_months, monthly_income, existing_monthly_obligations,
                    co_borrower_name, co_borrower_relation, status, created_at, created_by, version)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 'DRAFT', ?, ?, 0)
                """, a.getApplicationNumber(), a.getCustomerId(), a.getProduct(), a.getBranchCode(), a.getBranchName(),
                a.getRequestedAmount(), a.getTenureMonths(), a.getMonthlyIncome(), a.getExistingMonthlyObligations(),
                a.getCoBorrowerName(), a.getCoBorrowerRelation(), a.getCreatedAt(), a.getCreatedBy());
    }

    public Optional<LoanApplication> findById(Connection c, long id) throws SQLException {
        return Jdbc.queryOne(c, SELECT + " WHERE la.application_id = ?", MAPPER, id);
    }

    /** Row lock for the rest of the transaction (SELECT ... FOR UPDATE). */
    public Optional<LoanApplication> findByIdForUpdate(Connection c, long id) throws SQLException {
        return Jdbc.queryOne(c, SELECT + " WHERE la.application_id = ? FOR UPDATE OF la", MAPPER, id);
    }

    public Optional<LoanApplication> findByNumber(Connection c, String number) throws SQLException {
        return Jdbc.queryOne(c, SELECT + " WHERE la.application_number = ?", MAPPER, number);
    }

    public Optional<LoanApplication> findActive(Connection c, long customerId, Product product) throws SQLException {
        return Jdbc.queryOne(c, SELECT + """
                 WHERE la.customer_id = ? AND la.product = ? AND la.status IN ('DRAFT','UNDER_REVIEW','APPROVED')
                """, MAPPER, customerId, product);
    }

    public List<LoanApplication> findByCustomer(Connection c, long customerId) throws SQLException {
        return Jdbc.query(c, SELECT + " WHERE la.customer_id = ? ORDER BY la.created_at DESC, la.application_id DESC",
                MAPPER, customerId);
    }

    public List<LoanApplication> findActiveByCustomer(Connection c, long customerId) throws SQLException {
        return Jdbc.query(c, SELECT + """
                 WHERE la.customer_id = ? AND la.status IN ('DRAFT','UNDER_REVIEW','APPROVED') ORDER BY la.created_at
                """, MAPPER, customerId);
    }

    public List<LoanApplication> findByStatus(Connection c, ApplicationStatus status) throws SQLException {
        return Jdbc.query(c, SELECT + " WHERE la.status = ? ORDER BY la.submitted_at, la.application_id", MAPPER, status);
    }

    public PageResult<LoanApplication> search(Connection c, Filter f, int page, int size) throws SQLException {
        StringBuilder where = new StringBuilder(" WHERE 1=1");
        List<Object> params = new ArrayList<>();
        if (f.product() != null) {
            where.append(" AND la.product = ?");
            params.add(f.product());
        }
        if (f.statuses() != null && !f.statuses().isEmpty()) {
            where.append(" AND la.status IN (").append("?,".repeat(f.statuses().size() - 1)).append("?)");
            params.addAll(f.statuses());
        }
        if (f.branchCode() != null && !f.branchCode().isBlank()) {
            where.append(" AND la.branch_code = ?");
            params.add(f.branchCode());
        }
        if (f.customerId() != null) {
            where.append(" AND la.customer_id = ?");
            params.add(f.customerId());
        }
        if (f.createdBy() != null && !f.createdBy().isBlank()) {
            where.append(" AND la.created_by = ?");
            params.add(f.createdBy());
        }
        if (f.query() != null && !f.query().isBlank()) {
            String q = f.query().trim();
            where.append(" AND (la.application_number LIKE ? OR cu.full_name LIKE ? OR cu.customer_code = ? OR cu.mobile = ?)");
            params.add("%" + CustomerDao.escapeLike(q.toUpperCase()) + "%");
            params.add("%" + CustomerDao.escapeLike(q) + "%");
            params.add(q.toUpperCase());
            params.add(q);
        }
        if (f.from() != null) {
            where.append(" AND la.created_at >= ?");
            params.add(f.from().atStartOfDay());
        }
        if (f.to() != null) {
            where.append(" AND la.created_at < ?");
            params.add(f.to().plusDays(1).atStartOfDay());
        }
        String sortExpr = SORTS.getOrDefault(f.sort() == null ? "" : f.sort(), "la.created_at");
        String order = " ORDER BY " + sortExpr + (f.desc() ? " DESC" : " ASC") + ", la.application_id DESC";
        String from = " FROM loan_application la JOIN customer cu ON cu.customer_id = la.customer_id";
        long total = Jdbc.count(c, "SELECT COUNT(*)" + from + where, params.toArray());
        List<Object> p = new ArrayList<>(params);
        p.add(size);
        p.add(page * size);
        List<LoanApplication> rows = Jdbc.query(c, SELECT + where + order + " LIMIT ? OFFSET ?", MAPPER, p.toArray());
        return new PageResult<>(rows, total, page, size);
    }

    /** DRAFT-only edit, optimistic on version. */
    public int updateDraft(Connection c, LoanApplication a, int expectedVersion) throws SQLException {
        return Jdbc.update(c, """
                UPDATE loan_application SET product = ?, branch_code = ?, branch_name = ?, requested_amount = ?,
                    tenure_months = ?, monthly_income = ?, existing_monthly_obligations = ?, co_borrower_name = ?,
                    co_borrower_relation = ?, updated_at = ?, updated_by = ?, version = version + 1
                WHERE application_id = ? AND status = 'DRAFT' AND version = ?
                """, a.getProduct(), a.getBranchCode(), a.getBranchName(), a.getRequestedAmount(), a.getTenureMonths(),
                a.getMonthlyIncome(), a.getExistingMonthlyObligations(), a.getCoBorrowerName(), a.getCoBorrowerRelation(),
                a.getUpdatedAt(), a.getUpdatedBy(), a.getApplicationId(), expectedVersion);
    }

    /** Stores the assessment and moves DRAFT to UNDER_REVIEW or REJECTED. */
    public int updateSubmission(Connection c, long id, ApplicationStatus newStatus, RejectionStage rejectionStage,
                                BigDecimal rate, BigDecimal emi, BigDecimal foir, boolean eligible, String reasonsJson,
                                String snapshotJson, LocalDateTime at, String user, int expectedVersion) throws SQLException {
        return Jdbc.update(c, """
                UPDATE loan_application SET status = ?, rejection_stage = ?, annual_interest_rate = ?, proposed_emi = ?,
                    foir_percentage = ?, eligible = ?, eligibility_reasons = ?, rule_snapshot = ?, submitted_at = ?,
                    submitted_by = ?, decided_at = ?, updated_at = ?, updated_by = ?, version = version + 1
                WHERE application_id = ? AND status = 'DRAFT' AND version = ?
                """, newStatus, rejectionStage, rate, emi, foir, eligible, reasonsJson, snapshotJson, at, user,
                newStatus == ApplicationStatus.REJECTED ? at : null, at, user, id, expectedVersion);
    }

    /** Reviewer decision on UNDER_REVIEW. */
    public int updateReviewDecision(Connection c, long id, ApplicationStatus newStatus, String reviewer, String reason,
                                    BigDecimal approvedAmount, RejectionStage rejectionStage, LocalDateTime at,
                                    int expectedVersion) throws SQLException {
        return Jdbc.update(c, """
                UPDATE loan_application SET status = ?, reviewer_code = ?, decision_reason = ?, decided_at = ?,
                    approved_amount = ?, rejection_stage = ?, updated_at = ?, updated_by = ?, version = version + 1
                WHERE application_id = ? AND status = 'UNDER_REVIEW' AND version = ?
                """, newStatus, reviewer, reason, at, approvedAmount, rejectionStage, at, reviewer, id, expectedVersion);
    }

    /** Credit officer submits credit approval (status stays APPROVED). */
    public int markCreditApproved(Connection c, long id, String officer, String remarks, LocalDateTime at, int expectedVersion)
            throws SQLException {
        return Jdbc.update(c, """
                UPDATE loan_application SET credit_approved_by = ?, credit_approved_at = ?, credit_decision_reason = ?,
                    updated_at = ?, updated_by = ?, version = version + 1
                WHERE application_id = ? AND status = 'APPROVED' AND credit_approved_at IS NULL AND version = ?
                """, officer, at, remarks, at, officer, id, expectedVersion);
    }

    /** Credit officer rejects at CREDIT APPROVAL (APPROVED -> REJECTED). */
    public int markCreditRejected(Connection c, long id, String officer, String reason, LocalDateTime at, int expectedVersion)
            throws SQLException {
        return Jdbc.update(c, """
                UPDATE loan_application SET status = 'REJECTED', rejection_stage = 'CREDIT_APPROVAL',
                    credit_decision_reason = ?, decided_at = ?, updated_at = ?, updated_by = ?, version = version + 1
                WHERE application_id = ? AND status = 'APPROVED' AND credit_approved_at IS NULL AND version = ?
                """, reason, at, at, officer, id, expectedVersion);
    }

    /** Generic guarded transition used by disbursement and the core push. */
    public int transition(Connection c, long id, ApplicationStatus from, ApplicationStatus to, String user,
                          LocalDateTime at, int expectedVersion) throws SQLException {
        return Jdbc.update(c, """
                UPDATE loan_application SET status = ?, updated_at = ?, updated_by = ?, version = version + 1
                WHERE application_id = ? AND status = ? AND version = ?
                """, to, at, user, id, from, expectedVersion);
    }

    /** CoreDataPush phase 1: claim DISBURSED rows nobody else is processing. */
    public List<LoanApplication> lockDisbursedBatch(Connection c, int limit) throws SQLException {
        return Jdbc.query(c, SELECT + """
                 WHERE la.status = 'DISBURSED'
                 ORDER BY la.application_id LIMIT ? FOR UPDATE OF la SKIP LOCKED
                """, MAPPER, limit);
    }

    /** CoreDataPush: CORE_BANKING_PUSH rows whose backoff has elapsed (crash recovery / retries). */
    public List<Long> findPushDue(Connection c, LocalDateTime now, int limit) throws SQLException {
        return Jdbc.query(c, """
                SELECT application_id FROM loan_application
                WHERE status = 'CORE_BANKING_PUSH' AND (core_push_next_attempt_at IS NULL OR core_push_next_attempt_at <= ?)
                ORDER BY application_id LIMIT ?
                """, rs -> rs.getLong(1), now, limit);
    }

    /** Lock one CORE_BANKING_PUSH row without waiting (another instance may hold it). */
    public Optional<LoanApplication> lockForPush(Connection c, long id) throws SQLException {
        return Jdbc.queryOne(c, SELECT + """
                 WHERE la.application_id = ? AND la.status = 'CORE_BANKING_PUSH' FOR UPDATE OF la SKIP LOCKED
                """, MAPPER, id);
    }

    public void recordPushFailure(Connection c, long id, String error, LocalDateTime nextAttemptAt) throws SQLException {
        Jdbc.update(c, """
                UPDATE loan_application SET core_push_attempts = core_push_attempts + 1, core_push_last_error = ?,
                    core_push_next_attempt_at = ?
                WHERE application_id = ? AND status = 'CORE_BANKING_PUSH'
                """, HistoryDao.truncate(error, 1000), nextAttemptAt, id);
    }

    /** UNDER_REVIEW application with the customer mobile, for the overdue utility CSV. */
    public record PendingReview(LoanApplication application, String mobile) {
    }

    public List<PendingReview> findPendingReviews(Connection c) throws SQLException {
        return Jdbc.query(c, """
                SELECT la.*, cu.customer_code, cu.full_name AS customer_name, cu.mobile
                FROM loan_application la JOIN customer cu ON cu.customer_id = la.customer_id
                WHERE la.status = 'UNDER_REVIEW'
                ORDER BY la.submitted_at, la.application_id
                """, rs -> new PendingReview(MAPPER.map(rs), rs.getString("mobile")));
    }

    public long countByStatus(Connection c, ApplicationStatus status) throws SQLException {
        return Jdbc.count(c, "SELECT COUNT(*) FROM loan_application WHERE status = ?", status);
    }
}
