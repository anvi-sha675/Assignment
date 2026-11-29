package com.sanchay.los.dao;

import java.sql.Connection;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.Optional;

/** Stores Idempotency-Key -> created resource, so retries of the same request return the same result. */
public class IdempotencyDao {

    public record IdempotencyRecord(String key, String scope, String userCode, String requestHash, long resourceId) {
    }

    /** Locking read so a concurrent retry waits for the first request to commit. */
    public Optional<IdempotencyRecord> findForUpdate(Connection c, String key) throws SQLException {
        return Jdbc.queryOne(c, "SELECT * FROM idempotency_record WHERE idempotency_key = ? FOR UPDATE",
                rs -> new IdempotencyRecord(rs.getString("idempotency_key"), rs.getString("scope"),
                        rs.getString("user_code"), rs.getString("request_hash"), rs.getLong("resource_id")), key);
    }

    public void insert(Connection c, String key, String scope, String user, String requestHash, long resourceId,
                       LocalDateTime at) throws SQLException {
        Jdbc.update(c, """
                INSERT INTO idempotency_record (idempotency_key, scope, user_code, request_hash, resource_id, created_at)
                VALUES (?, ?, ?, ?, ?, ?)
                """, key, scope, user, requestHash, resourceId, at);
    }
}
