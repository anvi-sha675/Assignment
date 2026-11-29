package com.sanchay.los.dao;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.SQLIntegrityConstraintViolationException;
import java.sql.Statement;
import java.sql.Types;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Small, explicit PreparedStatement helpers. Every value is bound with a typed setter;
 * SQL is never built by concatenating user input.
 */
public final class Jdbc {
    public static final int ER_DUP_ENTRY = 1062;
    public static final int ER_CHECK_CONSTRAINT_VIOLATED = 3819;
    private static final Pattern DUP_KEY = Pattern.compile("for key '(?:[^.']+\\.)?([^']+)'");

    private Jdbc() {
    }

    public static <T> List<T> query(Connection c, String sql, RowMapper<T> mapper, Object... params) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            bind(ps, params);
            try (ResultSet rs = ps.executeQuery()) {
                List<T> out = new ArrayList<>();
                while (rs.next()) {
                    out.add(mapper.map(rs));
                }
                return out;
            }
        }
    }

    public static <T> Optional<T> queryOne(Connection c, String sql, RowMapper<T> mapper, Object... params) throws SQLException {
        List<T> rows = query(c, sql, mapper, params);
        if (rows.size() > 1) {
            throw new SQLException("Expected at most one row but got " + rows.size());
        }
        return rows.isEmpty() ? Optional.empty() : Optional.of(rows.get(0));
    }

    public static long count(Connection c, String sql, Object... params) throws SQLException {
        return queryOne(c, sql, rs -> rs.getLong(1), params).orElse(0L);
    }

    public static int update(Connection c, String sql, Object... params) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            bind(ps, params);
            return ps.executeUpdate();
        }
    }

    /** Executes an INSERT and returns the generated AUTO_INCREMENT key. */
    public static long insert(Connection c, String sql, Object... params) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            bind(ps, params);
            ps.executeUpdate();
            try (ResultSet keys = ps.getGeneratedKeys()) {
                if (!keys.next()) {
                    throw new SQLException("No generated key returned");
                }
                return keys.getLong(1);
            }
        }
    }

    public static void bind(PreparedStatement ps, Object... params) throws SQLException {
        for (int i = 0; i < params.length; i++) {
            int idx = i + 1;
            Object p = params[i];
            if (p == null) {
                ps.setNull(idx, Types.NULL);
            } else if (p instanceof String s) {
                ps.setString(idx, s);
            } else if (p instanceof BigDecimal bd) {
                ps.setBigDecimal(idx, bd);
            } else if (p instanceof Integer n) {
                ps.setInt(idx, n);
            } else if (p instanceof Long n) {
                ps.setLong(idx, n);
            } else if (p instanceof Boolean b) {
                ps.setBoolean(idx, b);
            } else if (p instanceof LocalDate d) {
                ps.setObject(idx, d);
            } else if (p instanceof LocalDateTime t) {
                ps.setObject(idx, t);
            } else if (p instanceof Enum<?> e) {
                ps.setString(idx, e.name());
            } else if (p instanceof byte[] bytes) {
                ps.setBytes(idx, bytes);
            } else {
                throw new IllegalArgumentException("Unsupported JDBC parameter type " + p.getClass().getName());
            }
        }
    }

    public static LocalDate localDate(ResultSet rs, String col) throws SQLException {
        return rs.getObject(col, LocalDate.class);
    }

    public static LocalDateTime localDateTime(ResultSet rs, String col) throws SQLException {
        return rs.getObject(col, LocalDateTime.class);
    }

    public static Integer nullableInt(ResultSet rs, String col) throws SQLException {
        int v = rs.getInt(col);
        return rs.wasNull() ? null : v;
    }

    public static Boolean nullableBoolean(ResultSet rs, String col) throws SQLException {
        boolean v = rs.getBoolean(col);
        return rs.wasNull() ? null : v;
    }

    public static <E extends Enum<E>> E enumOrNull(ResultSet rs, String col, Class<E> type) throws SQLException {
        String v = rs.getString(col);
        return v == null ? null : Enum.valueOf(type, v);
    }

    public static boolean isDuplicateKey(Throwable e) {
        SQLException se = findSqlException(e);
        return se != null && (se.getErrorCode() == ER_DUP_ENTRY
                || (se instanceof SQLIntegrityConstraintViolationException && String.valueOf(se.getMessage()).contains("Duplicate entry")));
    }

    /** Name of the UNIQUE key that a duplicate-entry error refers to, e.g. "uk_disbursement_reference". */
    public static String violatedKey(Throwable e) {
        SQLException se = findSqlException(e);
        if (se == null || se.getMessage() == null) {
            return "";
        }
        Matcher m = DUP_KEY.matcher(se.getMessage());
        return m.find() ? m.group(1) : "";
    }

    public static SQLException findSqlException(Throwable e) {
        Throwable t = e;
        while (t != null) {
            if (t instanceof SQLException se) {
                return se;
            }
            t = t.getCause();
        }
        return null;
    }
}
