package com.sanchay.los.web.controller;

import com.sanchay.los.service.ReportService;
import com.sanchay.los.web.security.CurrentUser;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** The six reports from sql/reports.sql: run, export (CSV / XLSX), and the exact SQL for the "View SQL" drawer. */
@RestController
@RequestMapping("/api/v1/reports")
@Tag(name = "Reports")
public class ReportController {
    private static final Set<String> CONTROL = Set.of("sort", "dir", "page", "size", "format");
    private final ReportService reports;
    private final CurrentUser currentUser;

    public ReportController(ReportService reports, CurrentUser currentUser) {
        this.reports = reports;
        this.currentUser = currentUser;
    }

    @GetMapping
    public List<ReportService.ReportInfo> list() {
        return reports.list();
    }

    @GetMapping("/{code}")
    public ReportService.ReportOutput run(@PathVariable String code, @RequestParam Map<String, String> params,
                                          @RequestParam(required = false) String sort,
                                          @RequestParam(required = false) String dir,
                                          @RequestParam(defaultValue = "0") int page,
                                          @RequestParam(defaultValue = "50") int size) {
        return reports.run(code, filters(params), sort, dir == null ? null : dir.equalsIgnoreCase("desc"), page, size);
    }

    @GetMapping("/{code}/export")
    public ResponseEntity<byte[]> export(@PathVariable String code, @RequestParam Map<String, String> params,
                                         @RequestParam(defaultValue = "csv") String format,
                                         @RequestParam(required = false) String sort,
                                         @RequestParam(required = false) String dir, HttpServletRequest request) {
        ReportService.Export e = reports.export(code, filters(params), sort, dir == null ? null : dir.equalsIgnoreCase("desc"),
                format, currentUser.context(request));
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename(e.fileName()).build().toString())
                .header(HttpHeaders.CACHE_CONTROL, "no-store")
                .contentType(MediaType.parseMediaType(e.contentType())).body(e.bytes());
    }

    private static Map<String, String> filters(Map<String, String> all) {
        Map<String, String> m = new HashMap<>(all);
        m.keySet().removeAll(CONTROL);
        return m;
    }
}
