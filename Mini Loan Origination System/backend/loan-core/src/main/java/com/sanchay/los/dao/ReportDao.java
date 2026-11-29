package com.sanchay.los.dao;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.sql.Types;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Loads named, parameterised report queries from sql/reports.sql (marker comments) and runs them
 * with PreparedStatement. Sort columns are whitelisted per report via the @SORT marker.
 */
public class ReportDao {

    public record ReportDefinition(String code, String title, List<String> params, Map<String, String> sorts,
                                   String defaultSortKey, boolean defaultDesc, String sql) {
        public boolean paged() {
            return params.contains("limit");
        }
    }

    public record Column(String name, String type) {
    }

    public record ReportResult(List<Column> columns, List<Map<String, Object>> rows) {
    }

    private final Map<String, ReportDefinition> definitions;

    public ReportDao() {
        this(ReportDao.class.getResourceAsStream("/sql/reports.sql"));
    }

    public ReportDao(InputStream source) {
        if (source == null) {
            throw new IllegalStateException("sql/reports.sql not found on classpath");
        }
        try (BufferedReader r = new BufferedReader(new InputStreamReader(source, StandardCharsets.UTF_8))) {
            this.definitions = Collections.unmodifiableMap(parse(r.lines().toList()));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public Map<String, ReportDefinition> definitions() {
        return definitions;
    }

    public ReportDefinition definition(String code) {
        ReportDefinition d = definitions.get(code);
        if (d == null) {
            throw new IllegalArgumentException("Unknown report " + code);
        }
        return d;
    }

    static Map<String, ReportDefinition> parse(List<String> lines) {
        Map<String, ReportDefinition> out = new LinkedHashMap<>();
        String code = null;
        String title = null;
        List<String> params = List.of();
        Map<String, String> sorts = Map.of();
        String defaultSort = null;
        boolean defaultDesc = false;
        StringBuilder sql = new StringBuilder();
        for (String raw : lines) {
            String line = raw.strip();
            if (line.startsWith("-- @REPORT")) {
                if (code != null) {
                    out.put(code, new ReportDefinition(code, title, params, sorts, defaultSort, defaultDesc, clean(sql)));
                }
                code = line.substring("-- @REPORT".length()).trim();
                title = code;
                params = List.of();
                sorts = Map.of();
                defaultSort = null;
                defaultDesc = false;
                sql.setLength(0);
            } else if (code == null) {
                continue;
            } else if (line.startsWith("-- @TITLE")) {
                title = line.substring("-- @TITLE".length()).trim();
            } else if (line.startsWith("-- @PARAMS")) {
                String p = line.substring("-- @PARAMS".length()).trim();
                params = p.isEmpty() ? List.of() : Arrays.stream(p.split(",")).map(String::trim).toList();
            } else if (line.startsWith("-- @SORT")) {
                Map<String, String> m = new LinkedHashMap<>();
                for (String pair : line.substring("-- @SORT".length()).trim().split(",")) {
                    String[] kv = pair.trim().split("=", 2);
                    m.put(kv[0].trim(), kv[1].trim());
                }
                sorts = Collections.unmodifiableMap(m);
            } else if (line.startsWith("-- @DEFAULT_SORT")) {
                String[] parts = line.substring("-- @DEFAULT_SORT".length()).trim().split("\\s+");
                defaultSort = parts[0];
                defaultDesc = parts.length > 1 && parts[1].equalsIgnoreCase("DESC");
            } else if (!line.startsWith("--")) {
                sql.append(raw).append('\n');
            }
        }
        if (code != null) {
            out.put(code, new ReportDefinition(code, title, params, sorts, defaultSort, defaultDesc, clean(sql)));
        }
        return out;
    }

    private static String clean(StringBuilder sql) {
        String s = sql.toString().strip();
        return s.endsWith(";") ? s.substring(0, s.length() - 1).strip() : s;
    }

    /** The exact SQL that will be prepared (after the whitelisted sort is substituted). */
    public String resolveSql(ReportDefinition def, String sortKey, Boolean desc) {
        if (!def.sql().contains("{{SORT}}")) {
            return def.sql();
        }
        String key = sortKey != null && def.sorts().containsKey(sortKey) ? sortKey : def.defaultSortKey();
        boolean d = desc != null && sortKey != null && def.sorts().containsKey(sortKey) ? desc : def.defaultDesc();
        return def.sql().replace("{{SORT}}", def.sorts().get(key) + (d ? " DESC" : " ASC"));
    }

    /** Runs a report; values are looked up by parameter name, in @PARAMS order. */
    public ReportResult run(Connection c, ReportDefinition def, Map<String, Object> values, String sortKey, Boolean desc)
            throws SQLException {
        String sql = resolveSql(def, sortKey, desc);
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            Object[] bound = def.params().stream().map(values::get).toArray();
            Jdbc.bind(ps, bound);
            try (ResultSet rs = ps.executeQuery()) {
                ResultSetMetaData md = rs.getMetaData();
                List<Column> cols = new ArrayList<>();
                for (int i = 1; i <= md.getColumnCount(); i++) {
                    cols.add(new Column(md.getColumnLabel(i), typeOf(md.getColumnType(i))));
                }
                List<Map<String, Object>> rows = new ArrayList<>();
                while (rs.next()) {
                    Map<String, Object> row = new LinkedHashMap<>();
                    for (int i = 1; i <= cols.size(); i++) {
                        row.put(cols.get(i - 1).name(), read(rs, i, cols.get(i - 1).type()));
                    }
                    rows.add(row);
                }
                return new ReportResult(cols, rows);
            }
        }
    }

    private static String typeOf(int sqlType) {
        return switch (sqlType) {
            case Types.DECIMAL, Types.NUMERIC -> "decimal";
            case Types.INTEGER, Types.BIGINT, Types.SMALLINT, Types.TINYINT -> "integer";
            case Types.DATE -> "date";
            case Types.TIMESTAMP, Types.TIMESTAMP_WITH_TIMEZONE -> "datetime";
            default -> "text";
        };
    }

    private static Object read(ResultSet rs, int i, String type) throws SQLException {
        Object v = switch (type) {
            case "decimal" -> rs.getBigDecimal(i);
            case "integer" -> rs.getLong(i);
            case "date" -> rs.getObject(i, LocalDate.class);
            case "datetime" -> rs.getObject(i, LocalDateTime.class);
            default -> rs.getString(i);
        };
        return rs.wasNull() ? null : v;
    }
}
