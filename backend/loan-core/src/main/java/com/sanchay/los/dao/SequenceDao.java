package com.sanchay.los.dao;

import java.sql.Connection;
import java.sql.SQLException;

// counters locked with FOR UPDATE so numbers never repeat
public class SequenceDao {

    public long next(Connection c, String sequenceName) throws SQLException {
        // create the counter if missing, INSERT IGNORE is fine here
        Jdbc.update(c, "INSERT IGNORE INTO sequence_counter (seq_name, next_value) VALUES (?, 1)", sequenceName);
        long value = Jdbc.queryOne(c, "SELECT next_value FROM sequence_counter WHERE seq_name = ? FOR UPDATE",
                rs -> rs.getLong(1), sequenceName).orElseThrow(() -> new SQLException("Missing sequence " + sequenceName));
        Jdbc.update(c, "UPDATE sequence_counter SET next_value = next_value + 1 WHERE seq_name = ?", sequenceName);
        return value;
    }
}
