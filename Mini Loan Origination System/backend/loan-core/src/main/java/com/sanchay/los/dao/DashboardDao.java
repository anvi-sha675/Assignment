package com.sanchay.los.dao;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/** Aggregate queries behind the dashboard. Every number on the dashboard comes from here. */
public class DashboardDao {

    public record StageCount(String status, long count, BigDecimal amount) {
    }

    public record AttentionItem(long applicationId, String applicationNumber, String customerName, String product,
                                BigDecimal amount, String status, LocalDateTime since, long daysWaiting, String note) {
    }

    public record DailyPoint(LocalDate day, long count, BigDecimal amount) {
    }

    public record NamedCount(String name, long count) {
    }

    public List<StageCount> pipeline(Connection c) throws SQLException {
        return Jdbc.query(c, """
                SELECT status, COUNT(*) AS cnt,
                       COALESCE(SUM(CASE WHEN approved_amount IS NOT NULL THEN approved_amount ELSE requested_amount END), 0) AS amt
                FROM loan_application GROUP BY status
                """, rs -> new StageCount(rs.getString("status"), rs.getLong("cnt"), rs.getBigDecimal("amt")));
    }

    public List<AttentionItem> overdueReviews(Connection c, LocalDate businessDate, int thresholdDays, int limit) throws SQLException {
        return Jdbc.query(c, """
                SELECT la.application_id, la.application_number, cu.full_name, la.product, la.requested_amount, la.status,
                       la.submitted_at, DATEDIFF(?, DATE(la.submitted_at)) AS days_waiting
                FROM loan_application la JOIN customer cu ON cu.customer_id = la.customer_id
                WHERE la.status = 'UNDER_REVIEW' AND DATEDIFF(?, DATE(la.submitted_at)) > ?
                ORDER BY days_waiting DESC LIMIT ?
                """, rs -> new AttentionItem(rs.getLong(1), rs.getString(2), rs.getString(3), rs.getString(4),
                rs.getBigDecimal(5), rs.getString(6), Jdbc.localDateTime(rs, "submitted_at"), rs.getLong("days_waiting"),
                "Review overdue"), businessDate, businessDate, thresholdDays, limit);
    }

    public List<AttentionItem> creditApprovalsPending(Connection c, LocalDate businessDate, int limit) throws SQLException {
        return Jdbc.query(c, """
                SELECT la.application_id, la.application_number, cu.full_name, la.product, la.approved_amount, la.status,
                       la.decided_at, DATEDIFF(?, DATE(la.decided_at)) AS days_waiting
                FROM loan_application la JOIN customer cu ON cu.customer_id = la.customer_id
                WHERE la.status = 'APPROVED' AND la.credit_approved_at IS NULL
                ORDER BY la.decided_at LIMIT ?
                """, rs -> new AttentionItem(rs.getLong(1), rs.getString(2), rs.getString(3), rs.getString(4),
                rs.getBigDecimal(5), rs.getString(6), Jdbc.localDateTime(rs, "decided_at"), rs.getLong("days_waiting"),
                "Credit approval pending"), businessDate, limit);
    }

    public List<AttentionItem> approvedNotDisbursed(Connection c, LocalDate businessDate, int limit) throws SQLException {
        return Jdbc.query(c, """
                SELECT la.application_id, la.application_number, cu.full_name, la.product, la.approved_amount, la.status,
                       la.credit_approved_at, DATEDIFF(?, DATE(la.credit_approved_at)) AS days_waiting
                FROM loan_application la JOIN customer cu ON cu.customer_id = la.customer_id
                WHERE la.status = 'APPROVED' AND la.credit_approved_at IS NOT NULL
                ORDER BY la.credit_approved_at LIMIT ?
                """, rs -> new AttentionItem(rs.getLong(1), rs.getString(2), rs.getString(3), rs.getString(4),
                rs.getBigDecimal(5), rs.getString(6), Jdbc.localDateTime(rs, "credit_approved_at"), rs.getLong("days_waiting"),
                "Ready to disburse"), businessDate, limit);
    }

    public List<AttentionItem> corePushFailures(Connection c, int limit) throws SQLException {
        return Jdbc.query(c, """
                SELECT la.application_id, la.application_number, cu.full_name, la.product, la.approved_amount, la.status,
                       la.updated_at, la.core_push_attempts, la.core_push_last_error
                FROM loan_application la JOIN customer cu ON cu.customer_id = la.customer_id
                WHERE la.status IN ('DISBURSED','CORE_BANKING_PUSH') AND la.core_push_attempts > 0
                ORDER BY la.core_push_attempts DESC LIMIT ?
                """, rs -> new AttentionItem(rs.getLong(1), rs.getString(2), rs.getString(3), rs.getString(4),
                rs.getBigDecimal(5), rs.getString(6), Jdbc.localDateTime(rs, "updated_at"), rs.getLong(8),
                "Core push failed " + rs.getInt(8) + "x: " + rs.getString(9)), limit);
    }

    public List<DailyPoint> disbursementTrend(Connection c, LocalDate from, LocalDate to) throws SQLException {
        return Jdbc.query(c, """
                SELECT DATE(disbursed_at) AS day, COUNT(*) AS cnt, SUM(amount) AS amt
                FROM disbursement
                WHERE disbursed_at >= ? AND disbursed_at < ?
                GROUP BY DATE(disbursed_at) ORDER BY day
                """, rs -> new DailyPoint(Jdbc.localDate(rs, "day"), rs.getLong("cnt"), rs.getBigDecimal("amt")),
                from.atStartOfDay(), to.plusDays(1).atStartOfDay());
    }

    /** Distinct applications that reached each milestone (from the audit history). */
    public List<NamedCount> funnel(Connection c) throws SQLException {
        return Jdbc.query(c, """
                SELECT 'Created' AS stage, COUNT(*) AS cnt FROM loan_application
                UNION ALL SELECT 'Submitted', COUNT(*) FROM loan_application WHERE submitted_at IS NOT NULL
                UNION ALL SELECT 'Passed eligibility', COUNT(DISTINCT application_id) FROM application_history
                          WHERE action = 'SUBMIT' AND new_status = 'UNDER_REVIEW'
                UNION ALL SELECT 'Reviewer approved', COUNT(DISTINCT application_id) FROM application_history WHERE action = 'REVIEW_APPROVE'
                UNION ALL SELECT 'Credit approved', COUNT(DISTINCT application_id) FROM application_history WHERE action = 'CREDIT_APPROVE'
                UNION ALL SELECT 'Disbursed', COUNT(*) FROM disbursement
                UNION ALL SELECT 'Pushed to core', COUNT(*) FROM ng_core_banking
                """, rs -> new NamedCount(rs.getString(1), rs.getLong(2)));
    }

    /** Failed eligibility rules for submission rejections plus manual rejections by stage. */
    public List<NamedCount> topRejectionReasons(Connection c, int limit) throws SQLException {
        return Jdbc.query(c, """
                SELECT reason, cnt FROM (
                    SELECT jt.rule_code AS reason, COUNT(*) AS cnt
                    FROM loan_application la,
                         JSON_TABLE(la.eligibility_reasons, '$[*]' COLUMNS (rule_code VARCHAR(60) PATH '$.ruleCode')) jt
                    WHERE la.status = 'REJECTED' AND la.rejection_stage = 'SUBMISSION'
                    GROUP BY jt.rule_code
                    UNION ALL
                    SELECT 'REVIEWER_REJECTED', COUNT(*) FROM loan_application
                    WHERE status = 'REJECTED' AND rejection_stage = 'UNDER_REVIEW'
                    UNION ALL
                    SELECT 'CREDIT_REJECTED', COUNT(*) FROM loan_application
                    WHERE status = 'REJECTED' AND rejection_stage = 'CREDIT_APPROVAL'
                ) r WHERE cnt > 0 ORDER BY cnt DESC, reason LIMIT ?
                """, rs -> new NamedCount(rs.getString(1), rs.getLong(2)), limit);
    }
}
