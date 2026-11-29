package com.sanchay.los.web.controller;

import com.sanchay.los.model.ReconciliationReport;
import com.sanchay.los.model.SystemAlert;
import com.sanchay.los.model.UtilityName;
import com.sanchay.los.model.UtilityRun;
import com.sanchay.los.model.exception.NotFoundException;
import com.sanchay.los.service.AuditService;
import com.sanchay.los.service.ReconciliationService;
import com.sanchay.los.utility.scheduler.CoreDataPushUtility;
import com.sanchay.los.utility.scheduler.UtilitySchedulerManager;
import com.sanchay.los.web.dto.Views;
import com.sanchay.los.web.security.CurrentUser;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Background utilities, alerts, NG_CORE_BANKING and reconciliation. */
@RestController
@RequestMapping("/api/v1")
@Tag(name = "Utilities and core banking")
public class UtilityController {
    private final UtilitySchedulerManager scheduler;
    private final ReconciliationService reconciliation;
    private final AuditService audit;
    private final CurrentUser currentUser;

    public UtilityController(UtilitySchedulerManager scheduler, ReconciliationService reconciliation, AuditService audit,
                             CurrentUser currentUser) {
        this.scheduler = scheduler;
        this.reconciliation = reconciliation;
        this.audit = audit;
        this.currentUser = currentUser;
    }

    @GetMapping("/utilities/status")
    public Map<String, Object> status() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("overdueReview", scheduler.status(UtilityName.OVERDUE_REVIEW));
        m.put("coreDataPush", scheduler.status(UtilityName.CORE_DATA_PUSH));
        m.put("corePushHealthy", scheduler.corePushHealthy());
        m.put("exports", scheduler.exportFiles());
        return m;
    }

    @GetMapping("/utilities/runs")
    public List<UtilityRun> runs(@RequestParam(required = false) UtilityName utility) {
        if (utility != null) {
            return scheduler.status(utility).recentRuns();
        }
        List<UtilityRun> all = new ArrayList<>(scheduler.status(UtilityName.OVERDUE_REVIEW).recentRuns());
        all.addAll(scheduler.status(UtilityName.CORE_DATA_PUSH).recentRuns());
        all.sort((a, b) -> b.startedAt().compareTo(a.startedAt()));
        return all;
    }

    @PostMapping("/utilities/overdue/run")
    @PreAuthorize("hasRole('ADMIN')")
    public UtilityRun runOverdue(HttpServletRequest request) {
        var ctx = currentUser.context(request);
        UtilityRun run = scheduler.runOverdueNow(ctx.userCode());
        audit.record(AuditService.UTILITY_MANUAL_RUN, ctx, "utility/OVERDUE_REVIEW", "Run now: " + run.result(), true);
        return run;
    }

    @PostMapping("/utilities/core-push/run")
    @PreAuthorize("hasRole('ADMIN')")
    public CoreDataPushUtility.CycleResult runCorePush(HttpServletRequest request) {
        var ctx = currentUser.context(request);
        CoreDataPushUtility.CycleResult r = scheduler.runCorePushNow(ctx.userCode());
        audit.record(AuditService.UTILITY_MANUAL_RUN, ctx, "utility/CORE_DATA_PUSH",
                "Run now: pushed " + r.pushed() + ", recovered " + r.recovered() + ", failed " + r.failed(), true);
        return r;
    }

    @GetMapping("/utilities/exports")
    public List<UtilitySchedulerManager.ExportFile> exports() {
        return scheduler.exportFiles();
    }

    /** Download by whitelisted file name only (pending_reviews_yyyyMMdd.csv); no path traversal possible. */
    @GetMapping("/utilities/exports/{file}")
    public ResponseEntity<Resource> download(@PathVariable String file, HttpServletRequest request) {
        var path = scheduler.exportFile(file).orElseThrow(() -> new NotFoundException("No such export file"));
        audit.record(AuditService.FILE_DOWNLOAD, currentUser.context(request), "export/" + file, "CSV downloaded", true);
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename(file).build().toString())
                .contentType(MediaType.parseMediaType("text/csv; charset=UTF-8"))
                .body(new FileSystemResource(path));
    }

    @GetMapping("/alerts")
    public List<SystemAlert> alerts(@RequestParam(defaultValue = "200") int limit) {
        return reconciliation.alerts(limit);
    }

    @PostMapping("/alerts/{id}/ack")
    @PreAuthorize("hasAnyRole('REVIEWER','ADMIN')")
    public Map<String, Object> acknowledge(@PathVariable long id, HttpServletRequest request) {
        reconciliation.acknowledgeAlert(id, currentUser.context(request));
        return Map.of("acknowledged", id);
    }

    @GetMapping("/core-banking")
    public Views.PageView<?> core(@RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size) {
        var r = reconciliation.coreRecords(page, size);
        return new Views.PageView<>(r.items(), r.total(), r.page(), r.size(), r.totalPages());
    }

    @GetMapping("/core-banking/reconciliation")
    public Map<String, Object> reconcile() {
        ReconciliationReport r = reconciliation.reconcile();
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("report", r);
        m.put("healthy", r.healthy());
        return m;
    }
}
