package com.sanchay.los.dao;

import com.sanchay.los.model.AlertType;
import com.sanchay.los.model.SystemAlert;

import java.sql.Connection;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/** system_alerts with UNIQUE(application_id, alert_type): at most one alert per application per type. */
public class AlertDao {
    private static final RowMapper<SystemAlert> MAPPER = rs -> new SystemAlert(rs.getLong("alert_id"),
            rs.getLong("application_id"), rs.getString("application_number"), rs.getString("full_name"),
            AlertType.valueOf(rs.getString("alert_type")), Jdbc.localDate(rs, "alert_date"), rs.getString("details"),
            Jdbc.localDateTime(rs, "created_at"), rs.getString("acknowledged_by"), Jdbc.localDateTime(rs, "acknowledged_at"));

    private static final String SELECT = """
            SELECT a.*, la.application_number, cu.full_name
            FROM system_alerts a
            JOIN loan_application la ON la.application_id = a.application_id
            JOIN customer cu ON cu.customer_id = la.customer_id
            """;

    /**
     * Idempotent insert. With useAffectedRows=true on the connection, MySQL reports 1 for a new row
     * and 0 when the UNIQUE key already exists (the no-op update changes nothing).
     *
     * @return true if a new alert was created
     */
    public boolean insertIfAbsent(Connection c, long applicationId, AlertType type, LocalDate alertDate,
                                  String details, LocalDateTime createdAt) throws SQLException {
        int rows = Jdbc.update(c, """
                INSERT INTO system_alerts (application_id, alert_type, alert_date, details, created_at)
                VALUES (?, ?, ?, ?, ?)
                ON DUPLICATE KEY UPDATE alert_id = alert_id
                """, applicationId, type, alertDate, details, createdAt);
        return rows == 1;
    }

    public List<SystemAlert> findAll(Connection c, int limit) throws SQLException {
        return Jdbc.query(c, SELECT + " ORDER BY a.created_at DESC, a.alert_id DESC LIMIT ?", MAPPER, limit);
    }

    public List<SystemAlert> findByApplication(Connection c, long applicationId) throws SQLException {
        return Jdbc.query(c, SELECT + " WHERE a.application_id = ? ORDER BY a.created_at", MAPPER, applicationId);
    }

    public long count(Connection c) throws SQLException {
        return Jdbc.count(c, "SELECT COUNT(*) FROM system_alerts");
    }

    public int acknowledge(Connection c, long alertId, String user, LocalDateTime at) throws SQLException {
        return Jdbc.update(c, """
                UPDATE system_alerts SET acknowledged_by = ?, acknowledged_at = ?
                WHERE alert_id = ? AND acknowledged_at IS NULL
                """, user, at, alertId);
    }
}
