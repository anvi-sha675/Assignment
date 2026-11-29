package com.sanchay.los.dao;

import com.sanchay.los.model.CoreBankingRecord;
import com.sanchay.los.model.PageResult;
import com.sanchay.los.model.ReconciliationReport;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

/** NG_CORE_BANKING (simulated core system) with UNIQUE(application_id) and UNIQUE(disbursement_reference). */
public class CoreBankingDao {
    private static final RowMapper<CoreBankingRecord> MAPPER = rs -> new CoreBankingRecord(rs.getLong("core_id"),
            rs.getLong("customer_id"), rs.getString("customer_code"), rs.getLong("application_id"),
            rs.getString("application_number"), rs.getString("customer_name"), rs.getString("address"),
            Jdbc.localDate(rs, "date_of_birth"), rs.getString("kyc_details"), rs.getBigDecimal("approved_amount"),
            rs.getBigDecimal("disbursed_amount"), Jdbc.localDate(rs, "disbursed_date"),
            rs.getString("disbursement_reference"), Jdbc.localDateTime(rs, "pushed_at"));

    /**
     * Idempotent push: if a previous attempt already committed this application, the UNIQUE key turns
     * the insert into a no-op. Callers verify the row afterwards with {@link #findByApplication}.
     *
     * @return true if this call created the row
     */
    public boolean insertIfAbsent(Connection c, CoreBankingRecord r) throws SQLException {
        int rows = Jdbc.update(c, """
                INSERT INTO ng_core_banking (customer_id, customer_code, application_id, application_number, customer_name,
                                             address, date_of_birth, kyc_details, approved_amount, disbursed_amount,
                                             disbursed_date, disbursement_reference, pushed_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                ON DUPLICATE KEY UPDATE core_id = core_id
                """, r.customerId(), r.customerCode(), r.applicationId(), r.applicationNumber(), r.customerName(),
                r.address(), r.dateOfBirth(), r.kycDetails(), r.approvedAmount(), r.disbursedAmount(),
                r.disbursedDate(), r.disbursementReference(), r.pushedAt());
        return rows == 1;
    }

    public Optional<CoreBankingRecord> findByApplication(Connection c, long applicationId) throws SQLException {
        return Jdbc.queryOne(c, "SELECT * FROM ng_core_banking WHERE application_id = ?", MAPPER, applicationId);
    }

    public PageResult<CoreBankingRecord> list(Connection c, int page, int size) throws SQLException {
        long total = Jdbc.count(c, "SELECT COUNT(*) FROM ng_core_banking");
        List<CoreBankingRecord> rows = Jdbc.query(c,
                "SELECT * FROM ng_core_banking ORDER BY pushed_at DESC, core_id DESC LIMIT ? OFFSET ?", MAPPER, size, page * size);
        return new PageResult<>(rows, total, page, size);
    }

    public long count(Connection c) throws SQLException {
        return Jdbc.count(c, "SELECT COUNT(*) FROM ng_core_banking");
    }

    public long countDisbursedOrLater(Connection c) throws SQLException {
        return Jdbc.count(c, "SELECT COUNT(*) FROM loan_application WHERE status IN ('DISBURSED','CORE_BANKING_PUSH','EXIT')");
    }

    public long countExitedWithCore(Connection c) throws SQLException {
        return Jdbc.count(c, """
                SELECT COUNT(*) FROM loan_application la
                WHERE la.status = 'EXIT' AND EXISTS (SELECT 1 FROM ng_core_banking cb WHERE cb.application_id = la.application_id)
                """);
    }

    /** Duplicate core rows per application; always 0 because of uk_core_application, shown as proof. */
    public long countDuplicates(Connection c) throws SQLException {
        return Jdbc.count(c, """
                SELECT COUNT(*) FROM (SELECT application_id FROM ng_core_banking GROUP BY application_id HAVING COUNT(*) > 1) d
                """);
    }

    public BigDecimal sumDisbursed(Connection c) throws SQLException {
        return Jdbc.queryOne(c, """
                SELECT COALESCE(SUM(d.amount), 0) FROM disbursement d
                JOIN loan_application la ON la.application_id = d.application_id
                WHERE la.status IN ('DISBURSED','CORE_BANKING_PUSH','EXIT')
                """, rs -> rs.getBigDecimal(1)).orElse(BigDecimal.ZERO);
    }

    public BigDecimal sumCore(Connection c) throws SQLException {
        return Jdbc.queryOne(c, "SELECT COALESCE(SUM(disbursed_amount), 0) FROM ng_core_banking", rs -> rs.getBigDecimal(1))
                .orElse(BigDecimal.ZERO);
    }

    /** Applications that are disbursed or later but have no core row. */
    public List<ReconciliationReport.MissingItem> findNotInCore(Connection c) throws SQLException {
        return Jdbc.query(c, """
                SELECT la.application_id, la.application_number, la.status FROM loan_application la
                WHERE la.status IN ('DISBURSED','CORE_BANKING_PUSH','EXIT')
                  AND NOT EXISTS (SELECT 1 FROM ng_core_banking cb WHERE cb.application_id = la.application_id)
                ORDER BY la.application_id
                """, rs -> new ReconciliationReport.MissingItem(rs.getLong(1), rs.getString(2), rs.getString(3)));
    }

    /** approved vs disbursed vs core amounts that do not agree. */
    public List<ReconciliationReport.MismatchItem> findAmountMismatches(Connection c) throws SQLException {
        return Jdbc.query(c, """
                SELECT la.application_id, la.application_number, la.approved_amount, d.amount AS disbursed_amount,
                       cb.approved_amount AS core_approved, cb.disbursed_amount AS core_disbursed
                FROM loan_application la
                JOIN disbursement d ON d.application_id = la.application_id
                LEFT JOIN ng_core_banking cb ON cb.application_id = la.application_id
                WHERE la.status IN ('DISBURSED','CORE_BANKING_PUSH','EXIT')
                  AND (la.approved_amount <> d.amount
                       OR (cb.core_id IS NOT NULL AND (cb.approved_amount <> la.approved_amount OR cb.disbursed_amount <> d.amount)))
                ORDER BY la.application_id
                """, rs -> new ReconciliationReport.MismatchItem(rs.getLong(1), rs.getString(2), rs.getBigDecimal(3),
                rs.getBigDecimal(4), rs.getBigDecimal(5), rs.getBigDecimal(6)));
    }

    /** CORE_BANKING_PUSH rows that already failed at least once. */
    public List<ReconciliationReport.StuckItem> findStuck(Connection c) throws SQLException {
        return Jdbc.query(c, """
                SELECT application_id, application_number, status, core_push_attempts, core_push_last_error, core_push_next_attempt_at
                FROM loan_application
                WHERE status IN ('DISBURSED','CORE_BANKING_PUSH') AND core_push_attempts > 0
                ORDER BY application_id
                """, rs -> new ReconciliationReport.StuckItem(rs.getLong(1), rs.getString(2), rs.getString(3), rs.getInt(4),
                rs.getString(5), Jdbc.localDateTime(rs, "core_push_next_attempt_at")));
    }

    public Optional<LocalDateTime> lastPushedAt(Connection c) throws SQLException {
        return Jdbc.queryOne(c, "SELECT MAX(pushed_at) AS last_pushed FROM ng_core_banking",
                rs -> Optional.ofNullable(Jdbc.localDateTime(rs, "last_pushed"))).flatMap(v -> v);
    }
}
