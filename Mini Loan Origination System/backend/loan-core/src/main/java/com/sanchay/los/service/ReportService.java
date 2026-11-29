package com.sanchay.los.service;

import com.sanchay.los.dao.ReportDao;
import com.sanchay.los.dao.TransactionManager;
import com.sanchay.los.model.ApplicationStatus;
import com.sanchay.los.model.Product;
import com.sanchay.los.model.RequestContext;
import com.sanchay.los.model.exception.ValidationException;
import com.sanchay.los.utility.CsvWriter;
import com.sanchay.los.utility.IndianCurrencyFormatter;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.DataFormat;
import org.apache.poi.ss.usermodel.Font;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Runs the six reports from sql/reports.sql with typed, validated parameters and exports them as CSV
 * (UTF-8 BOM, Indian-formatted amounts) or XLSX (Apache POI, Indian number format). Exports are audited.
 */
public class ReportService {
    public static final int EXPORT_LIMIT = 100_000;
    private static final Set<String> WINDOW_COLUMNS = Set.of("total_rows", "total_requested");
    private static final DateTimeFormatter D = DateTimeFormatter.ofPattern("dd MMM yyyy", Locale.ENGLISH);
    private static final DateTimeFormatter DT = DateTimeFormatter.ofPattern("dd MMM yyyy HH:mm", Locale.ENGLISH);
    /** Excel number format with lakh/crore grouping. */
    private static final String INDIAN_XLSX_FORMAT = "[>=10000000]##\\,##\\,##\\,##0.00;[>=100000]##\\,##\\,##0.00;##,##0.00";

    private final TransactionManager tx;
    private final ReportDao dao;
    private final BusinessClock clock;
    private final SystemSettingsService settings;
    private final AuditService audit;

    public record ReportInfo(String code, String title, List<String> parameters, List<String> sortKeys) {
    }

    public record ReportOutput(ReportInfo info, String sql, List<ParamValue> parameters, List<ReportDao.Column> columns,
                               List<Map<String, Object>> rows, long totalRows, Map<String, BigDecimal> totals,
                               int page, int size) {
    }

    public record ParamValue(int position, String name, String value) {
    }

    public record Export(String fileName, String contentType, byte[] bytes) {
    }

    public ReportService(TransactionManager tx, ReportDao dao, BusinessClock clock, SystemSettingsService settings,
                         AuditService audit) {
        this.tx = tx;
        this.dao = dao;
        this.clock = clock;
        this.settings = settings;
        this.audit = audit;
    }

    public List<ReportInfo> list() {
        return dao.definitions().values().stream().map(this::info).toList();
    }

    private ReportInfo info(ReportDao.ReportDefinition d) {
        return new ReportInfo(d.code(), d.title(), d.params().stream().distinct()
                .filter(p -> !p.equals("limit") && !p.equals("offset")).toList(), List.copyOf(d.sorts().keySet()));
    }

    public ReportOutput run(String code, Map<String, String> raw, String sort, Boolean desc, int page, int size) {
        ReportDao.ReportDefinition def = definition(code);
        int s = size <= 0 ? 50 : Math.min(size, 500);
        int p = Math.max(0, page);
        Map<String, Object> values = bind(def, raw, s, p * s);
        return execute(def, values, sort, desc, p, s);
    }

    public Export export(String code, Map<String, String> raw, String sort, Boolean desc, String format, RequestContext ctx) {
        ReportDao.ReportDefinition def = definition(code);
        Map<String, Object> values = bind(def, raw, EXPORT_LIMIT, 0);
        ReportOutput out = execute(def, values, sort, desc, 0, EXPORT_LIMIT);
        String stamp = clock.today().format(DateTimeFormatter.BASIC_ISO_DATE);
        String base = code.toLowerCase(Locale.ROOT) + "_" + stamp;
        Export export = switch (format == null ? "csv" : format.toLowerCase(Locale.ROOT)) {
            case "csv" -> new Export(base + ".csv", "text/csv; charset=UTF-8", csv(out));
            case "xlsx" -> new Export(base + ".xlsx",
                    "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", xlsx(out));
            default -> throw ValidationException.field("format", "Format must be csv or xlsx");
        };
        audit.record(AuditService.REPORT_EXPORT, ctx, "report/" + code, export.fileName() + " (" + out.rows().size()
                + " rows) params " + raw, true);
        return export;
    }

    private ReportDao.ReportDefinition definition(String code) {
        try {
            return dao.definition(code == null ? "" : code.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new com.sanchay.los.model.exception.NotFoundException("Unknown report " + code);
        }
    }

    private ReportOutput execute(ReportDao.ReportDefinition def, Map<String, Object> values, String sort, Boolean desc,
                                 int page, int size) {
        ReportDao.ReportResult r = tx.read(c -> dao.run(c, def, values, sort, desc));
        List<ReportDao.Column> columns = r.columns().stream().filter(c -> !WINDOW_COLUMNS.contains(c.name())).toList();
        long totalRows = r.rows().size();
        Map<String, BigDecimal> totals = new LinkedHashMap<>();
        if (def.paged()) {
            if (!r.rows().isEmpty()) {
                totalRows = ((Number) r.rows().get(0).get("total_rows")).longValue();
                totals.put("requested_amount", (BigDecimal) r.rows().get(0).get("total_requested"));
            } else {
                totalRows = 0;
            }
            r.rows().forEach(row -> WINDOW_COLUMNS.forEach(row::remove));
        } else {
            for (ReportDao.Column col : columns) {
                if (col.type().equals("decimal") || (col.type().equals("integer") && col.name().endsWith("_count"))) {
                    BigDecimal sum = BigDecimal.ZERO;
                    for (Map<String, Object> row : r.rows()) {
                        Object v = row.get(col.name());
                        if (v instanceof BigDecimal b) {
                            sum = sum.add(b);
                        } else if (v instanceof Long l) {
                            sum = sum.add(BigDecimal.valueOf(l));
                        }
                    }
                    totals.put(col.name(), sum);
                }
            }
        }
        List<ParamValue> params = new ArrayList<>();
        for (int i = 0; i < def.params().size(); i++) {
            Object v = values.get(def.params().get(i));
            params.add(new ParamValue(i + 1, def.params().get(i), v == null ? "NULL" : v.toString()));
        }
        return new ReportOutput(info(def), dao.resolveSql(def, sort, desc), params, columns, r.rows(), totalRows,
                totals, page, size);
    }

    /** Converts raw string parameters to typed values, applying defaults. */
    private Map<String, Object> bind(ReportDao.ReportDefinition def, Map<String, String> raw, int limit, int offset) {
        Map<String, Object> v = new LinkedHashMap<>();
        Map<String, String> errors = new LinkedHashMap<>();
        LocalDate today = clock.today();
        for (String name : def.params()) {
            if (v.containsKey(name)) {
                continue;
            }
            String s = raw.get(name);
            s = s == null || s.isBlank() ? null : s.trim();
            try {
                switch (name) {
                    case "product" -> v.put(name, s == null ? null : Product.valueOf(s.toUpperCase(Locale.ROOT)).name());
                    case "status" -> v.put(name, s == null ? null : ApplicationStatus.valueOf(s.toUpperCase(Locale.ROOT)).name());
                    case "branch" -> {
                        if (s != null && !s.matches("^BR[0-9]{3}$")) {
                            errors.put(name, "Branch code looks like BR001");
                        }
                        v.put(name, s);
                    }
                    case "from" -> v.put(name, s == null ? (def.code().startsWith("R1") ? null : today.minusMonths(3).withDayOfMonth(1))
                            : LocalDate.parse(s));
                    case "to" -> v.put(name, s == null ? (def.code().startsWith("R1") ? null : today) : LocalDate.parse(s));
                    case "asOf" -> v.put(name, s == null ? today : LocalDate.parse(s));
                    case "granularity" -> {
                        String g = s == null ? "MONTHLY" : s.toUpperCase(Locale.ROOT);
                        if (!Set.of("DAILY", "MONTHLY", "QUARTERLY").contains(g)) {
                            errors.put(name, "Granularity must be DAILY, MONTHLY or QUARTERLY");
                        }
                        v.put(name, g);
                    }
                    case "thresholdDays" -> v.put(name, settings.overdueThresholdDays());
                    case "limit" -> v.put(name, limit);
                    case "offset" -> v.put(name, offset);
                    default -> errors.put(name, "Unsupported parameter");
                }
            } catch (IllegalArgumentException | DateTimeParseException e) {
                errors.put(name, "Invalid value \"" + s + "\"");
            }
        }
        if (v.get("from") instanceof LocalDate f && v.get("to") instanceof LocalDate t && f.isAfter(t)) {
            errors.put("to", "'To' date must be on or after 'From' date");
        }
        if (!errors.isEmpty()) {
            throw new ValidationException("Invalid report filters", errors);
        }
        return v;
    }

    // export formats

    static String label(String column) {
        StringBuilder sb = new StringBuilder();
        for (String part : column.split("_")) {
            if (part.isEmpty()) {
                continue;
            }
            if (sb.length() > 0) {
                sb.append(' ');
            }
            sb.append(Character.toUpperCase(part.charAt(0))).append(part.substring(1));
        }
        return sb.toString();
    }

    static String text(Object v) {
        if (v == null) {
            return "";
        }
        if (v instanceof BigDecimal b) {
            return IndianCurrencyFormatter.format(b);
        }
        if (v instanceof LocalDateTime t) {
            return DT.format(t);
        }
        if (v instanceof LocalDate d) {
            return D.format(d);
        }
        return v.toString();
    }

    private static byte[] csv(ReportOutput out) {
        List<String> header = out.columns().stream().map(c -> label(c.name())).toList();
        List<List<String>> rows = new ArrayList<>();
        for (Map<String, Object> row : out.rows()) {
            rows.add(out.columns().stream().map(c -> text(row.get(c.name()))).toList());
        }
        if (!out.totals().isEmpty()) {
            List<String> total = new ArrayList<>();
            for (int i = 0; i < out.columns().size(); i++) {
                String name = out.columns().get(i).name();
                BigDecimal t = out.totals().get(name);
                total.add(i == 0 ? "TOTAL" : t == null ? "" : name.endsWith("_count") ? t.toPlainString()
                        : IndianCurrencyFormatter.format(t));
            }
            rows.add(total);
        }
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        try {
            CsvWriter.write(bos, header, rows);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return bos.toByteArray();
    }

    private static byte[] xlsx(ReportOutput out) {
        try (XSSFWorkbook wb = new XSSFWorkbook(); ByteArrayOutputStream bos = new ByteArrayOutputStream()) {
            Sheet sheet = wb.createSheet(out.info().code());
            DataFormat fmt = wb.createDataFormat();
            Font bold = wb.createFont();
            bold.setBold(true);
            CellStyle head = wb.createCellStyle();
            head.setFont(bold);
            CellStyle money = wb.createCellStyle();
            money.setDataFormat(fmt.getFormat(INDIAN_XLSX_FORMAT));
            CellStyle moneyBold = wb.createCellStyle();
            moneyBold.setDataFormat(fmt.getFormat(INDIAN_XLSX_FORMAT));
            moneyBold.setFont(bold);
            Row h = sheet.createRow(0);
            for (int i = 0; i < out.columns().size(); i++) {
                Cell c = h.createCell(i);
                c.setCellValue(label(out.columns().get(i).name()));
                c.setCellStyle(head);
            }
            int r = 1;
            for (Map<String, Object> row : out.rows()) {
                Row x = sheet.createRow(r++);
                for (int i = 0; i < out.columns().size(); i++) {
                    Object v = row.get(out.columns().get(i).name());
                    Cell c = x.createCell(i);
                    if (v instanceof BigDecimal b) {
                        c.setCellValue(b.doubleValue());
                        c.setCellStyle(money);
                    } else if (v instanceof Long l) {
                        c.setCellValue(l);
                    } else {
                        c.setCellValue(text(v));
                    }
                }
            }
            if (!out.totals().isEmpty()) {
                Row x = sheet.createRow(r);
                for (int i = 0; i < out.columns().size(); i++) {
                    String name = out.columns().get(i).name();
                    Cell c = x.createCell(i);
                    BigDecimal t = out.totals().get(name);
                    if (i == 0) {
                        c.setCellValue("TOTAL");
                        c.setCellStyle(head);
                    } else if (t != null) {
                        c.setCellValue(t.doubleValue());
                        c.setCellStyle(name.endsWith("_count") ? head : moneyBold);
                    }
                }
            }
            for (int i = 0; i < out.columns().size(); i++) {
                sheet.autoSizeColumn(i);
            }
            wb.write(bos);
            return bos.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
