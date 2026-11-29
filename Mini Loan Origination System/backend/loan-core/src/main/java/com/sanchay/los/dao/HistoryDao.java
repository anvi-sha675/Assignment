package com.sanchay.los.dao;

import com.sanchay.los.model.ApplicationHistory;
import com.sanchay.los.model.ApplicationStatus;
import com.sanchay.los.model.HistoryAction;

import java.sql.Connection;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.List;

/** application_history: one row per state-changing action, written in the same transaction. */
public class HistoryDao {
    private static final RowMapper<ApplicationHistory> MAPPER = rs -> new ApplicationHistory(
            rs.getLong("history_id"), rs.getLong("application_id"),
            HistoryAction.valueOf(rs.getString("action")),
            Jdbc.enumOrNull(rs, "old_status", ApplicationStatus.class),
            ApplicationStatus.valueOf(rs.getString("new_status")),
            rs.getString("performed_by"), Jdbc.localDateTime(rs, "performed_at"), rs.getString("remarks"));

    /** Recent activity row with the application number for the dashboard feed. */
    public record ActivityRow(ApplicationHistory history, String applicationNumber, String customerName) {
    }

    public long insert(Connection c, long applicationId, HistoryAction action, ApplicationStatus oldStatus,
                       ApplicationStatus newStatus, String performedBy, LocalDateTime at, String remarks) throws SQLException {
        return Jdbc.insert(c, """
                INSERT INTO application_history (application_id, action, old_status, new_status, performed_by, performed_at, remarks)
                VALUES (?, ?, ?, ?, ?, ?, ?)
                """, applicationId, action, oldStatus, newStatus, performedBy, at, truncate(remarks, 2000));
    }

    public List<ApplicationHistory> findByApplication(Connection c, long applicationId) throws SQLException {
        return Jdbc.query(c, """
                SELECT * FROM application_history WHERE application_id = ?
                ORDER BY performed_at, history_id
                """, MAPPER, applicationId);
    }

    public long countByApplication(Connection c, long applicationId) throws SQLException {
        return Jdbc.count(c, "SELECT COUNT(*) FROM application_history WHERE application_id = ?", applicationId);
    }

    public List<ActivityRow> recent(Connection c, int limit) throws SQLException {
        return Jdbc.query(c, """
                SELECT h.*, la.application_number, cu.full_name
                FROM application_history h
                JOIN loan_application la ON la.application_id = h.application_id
                JOIN customer cu ON cu.customer_id = la.customer_id
                ORDER BY h.performed_at DESC, h.history_id DESC
                LIMIT ?
                """, rs -> new ActivityRow(MAPPER.map(rs), rs.getString("application_number"), rs.getString("full_name")), limit);
    }

    static String truncate(String s, int max) {
        return s == null || s.length() <= max ? s : s.substring(0, max - 1) + "…";
    }
}
