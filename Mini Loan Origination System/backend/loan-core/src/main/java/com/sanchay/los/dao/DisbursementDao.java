package com.sanchay.los.dao;

import com.sanchay.los.model.Disbursement;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.Optional;

/** disbursement: UNIQUE(application_id), UNIQUE(reference), UNIQUE(idempotency_key). */
public class DisbursementDao {
    static final RowMapper<Disbursement> MAPPER = rs -> new Disbursement(rs.getLong("disbursement_id"),
            rs.getLong("application_id"), rs.getString("reference"), rs.getBigDecimal("amount"),
            rs.getString("branch_code"), Jdbc.localDateTime(rs, "disbursed_at"), rs.getString("disbursed_by"),
            rs.getString("idempotency_key"));

    public long insert(Connection c, long applicationId, String reference, BigDecimal amount, String branchCode,
                       LocalDateTime at, String user, String idempotencyKey) throws SQLException {
        return Jdbc.insert(c, """
                INSERT INTO disbursement (application_id, reference, amount, branch_code, disbursed_at, disbursed_by, idempotency_key)
                VALUES (?, ?, ?, ?, ?, ?, ?)
                """, applicationId, reference, amount, branchCode, at, user, idempotencyKey);
    }

    public Optional<Disbursement> findById(Connection c, long id) throws SQLException {
        return Jdbc.queryOne(c, "SELECT * FROM disbursement WHERE disbursement_id = ?", MAPPER, id);
    }

    public Optional<Disbursement> findByApplication(Connection c, long applicationId) throws SQLException {
        return Jdbc.queryOne(c, "SELECT * FROM disbursement WHERE application_id = ?", MAPPER, applicationId);
    }

    public Optional<Disbursement> findByReference(Connection c, String reference) throws SQLException {
        return Jdbc.queryOne(c, "SELECT * FROM disbursement WHERE reference = ?", MAPPER, reference);
    }

    public long countByApplication(Connection c, long applicationId) throws SQLException {
        return Jdbc.count(c, "SELECT COUNT(*) FROM disbursement WHERE application_id = ?", applicationId);
    }
}
