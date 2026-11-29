package com.sanchay.los.dao;

import java.sql.Connection;
import java.sql.SQLException;

/**
 * Gap-free counters from sequence_counter. The row is locked with SELECT ... FOR UPDATE inside the
 * caller's transaction, so two concurrent creators can never receive the same number (no MAX()+1).
 */
public class SequenceDao {

    public long next(Connection c, String sequenceName) throws SQLException {
        // Lazily create counters such as "PL/BR001/2026". INSERT IGNORE is safe here: the only
        // possible conflict is the primary key of a counter that already exists.
        Jdbc.update(c, "INSERT IGNORE INTO sequence_counter (seq_name, next_value) VALUES (?, 1)", sequenceName);
        long value = Jdbc.queryOne(c, "SELECT next_value FROM sequence_counter WHERE seq_name = ? FOR UPDATE",
                rs -> rs.getLong(1), sequenceName).orElseThrow(() -> new SQLException("Missing sequence " + sequenceName));
        Jdbc.update(c, "UPDATE sequence_counter SET next_value = next_value + 1 WHERE seq_name = ?", sequenceName);
        return value;
    }
}
