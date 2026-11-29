package com.sanchay.los.dao;

import com.sanchay.los.model.RunResult;
import com.sanchay.los.model.TriggerType;
import com.sanchay.los.model.UtilityName;
import com.sanchay.los.model.UtilityRun;

import java.sql.Connection;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

public class UtilityRunDao {
    private static final RowMapper<UtilityRun> MAPPER = rs -> new UtilityRun(rs.getLong("run_id"),
            UtilityName.valueOf(rs.getString("utility_name")), TriggerType.valueOf(rs.getString("trigger_type")),
            Jdbc.localDateTime(rs, "started_at"), Jdbc.localDateTime(rs, "completed_at"),
            RunResult.valueOf(rs.getString("result")), rs.getInt("applications_processed"), rs.getInt("alerts_created"),
            rs.getString("file_path"), rs.getString("error_message"), rs.getString("triggered_by"));

    public long insert(Connection c, UtilityName name, TriggerType trigger, LocalDateTime startedAt, LocalDateTime completedAt,
                       RunResult result, int processed, int alerts, String filePath, String error, String triggeredBy) throws SQLException {
        return Jdbc.insert(c, """
                INSERT INTO utility_run (utility_name, trigger_type, started_at, completed_at, result,
                                         applications_processed, alerts_created, file_path, error_message, triggered_by)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, name, trigger, startedAt, completedAt, result, processed, alerts, filePath,
                HistoryDao.truncate(error, 2000), triggeredBy);
    }

    public void complete(Connection c, long runId, LocalDateTime completedAt, RunResult result, int processed,
                         int alerts, String filePath, String error) throws SQLException {
        Jdbc.update(c, """
                UPDATE utility_run SET completed_at = ?, result = ?, applications_processed = ?, alerts_created = ?,
                                       file_path = ?, error_message = ?
                WHERE run_id = ?
                """, completedAt, result, processed, alerts, filePath, HistoryDao.truncate(error, 2000), runId);
    }

    public List<UtilityRun> findRecent(Connection c, UtilityName name, int limit) throws SQLException {
        if (name == null) {
            return Jdbc.query(c, "SELECT * FROM utility_run ORDER BY started_at DESC, run_id DESC LIMIT ?", MAPPER, limit);
        }
        return Jdbc.query(c, "SELECT * FROM utility_run WHERE utility_name = ? ORDER BY started_at DESC, run_id DESC LIMIT ?",
                MAPPER, name, limit);
    }

    public Optional<UtilityRun> findLast(Connection c, UtilityName name) throws SQLException {
        return findRecent(c, name, 1).stream().findFirst();
    }

    public long count(Connection c, UtilityName name) throws SQLException {
        return Jdbc.count(c, "SELECT COUNT(*) FROM utility_run WHERE utility_name = ?", name);
    }
}
