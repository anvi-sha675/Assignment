package com.sanchay.los.dao;

import com.sanchay.los.model.AuditEvent;
import com.sanchay.los.model.PageResult;

import java.sql.Connection;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/** Security audit log (logins, failed logins, config / business-date / user changes, exports). */
public class AuditDao {
    private static final RowMapper<AuditEvent> MAPPER = rs -> new AuditEvent(rs.getLong("audit_id"),
            rs.getString("event_type"), rs.getString("user_code"), Jdbc.localDateTime(rs, "occurred_at"),
            Jdbc.localDate(rs, "business_date"), rs.getString("ip_address"), rs.getString("user_agent"),
            rs.getString("target"), rs.getString("details"), rs.getString("outcome"));

    public long insert(Connection c, String eventType, String userCode, LocalDateTime occurredAt, LocalDate businessDate,
                       String ip, String userAgent, String target, String details, boolean success) throws SQLException {
        return Jdbc.insert(c, """
                INSERT INTO audit_log (event_type, user_code, occurred_at, business_date, ip_address, user_agent, target, details, outcome)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, eventType, userCode, occurredAt, businessDate, HistoryDao.truncate(ip, 64),
                HistoryDao.truncate(userAgent, 300), HistoryDao.truncate(target, 120),
                HistoryDao.truncate(details, 2000), success ? "SUCCESS" : "FAILURE");
    }

    public PageResult<AuditEvent> search(Connection c, String eventType, String userCode, LocalDate from, LocalDate to,
                                         int page, int size) throws SQLException {
        StringBuilder where = new StringBuilder(" WHERE 1=1");
        List<Object> params = new ArrayList<>();
        if (eventType != null && !eventType.isBlank()) {
            where.append(" AND event_type = ?");
            params.add(eventType);
        }
        if (userCode != null && !userCode.isBlank()) {
            where.append(" AND user_code = ?");
            params.add(userCode);
        }
        if (from != null) {
            where.append(" AND occurred_at >= ?");
            params.add(from.atStartOfDay());
        }
        if (to != null) {
            where.append(" AND occurred_at < ?");
            params.add(to.plusDays(1).atStartOfDay());
        }
        long total = Jdbc.count(c, "SELECT COUNT(*) FROM audit_log" + where, params.toArray());
        List<Object> pageParams = new ArrayList<>(params);
        pageParams.add(size);
        pageParams.add(page * size);
        List<AuditEvent> rows = Jdbc.query(c, "SELECT * FROM audit_log" + where
                + " ORDER BY occurred_at DESC, audit_id DESC LIMIT ? OFFSET ?", MAPPER, pageParams.toArray());
        return new PageResult<>(rows, total, page, size);
    }

    public List<String> eventTypes(Connection c) throws SQLException {
        return Jdbc.query(c, "SELECT DISTINCT event_type FROM audit_log ORDER BY event_type", rs -> rs.getString(1));
    }
}
