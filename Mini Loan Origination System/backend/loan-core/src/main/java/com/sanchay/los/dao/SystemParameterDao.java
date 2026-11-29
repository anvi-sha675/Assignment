package com.sanchay.los.dao;

import java.sql.Connection;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.Optional;

/** Key/value settings in system_parameter (business date, schedules, thresholds). */
public class SystemParameterDao {

    public Optional<String> get(Connection c, String key) throws SQLException {
        return Jdbc.queryOne(c, "SELECT param_value FROM system_parameter WHERE param_key = ?",
                rs -> Optional.ofNullable(rs.getString(1)), key).flatMap(v -> v);
    }

    public void set(Connection c, String key, String value, String user, LocalDateTime at) throws SQLException {
        Jdbc.update(c, """
                INSERT INTO system_parameter (param_key, param_value, updated_at, updated_by)
                VALUES (?, ?, ?, ?)
                ON DUPLICATE KEY UPDATE param_value = VALUES(param_value),
                                        updated_at = VALUES(updated_at),
                                        updated_by = VALUES(updated_by)
                """, key, value, at, user);
    }
}
