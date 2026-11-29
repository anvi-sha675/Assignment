package com.sanchay.los.web.controller;

import com.sanchay.los.dao.LoanApplicationDao;
import com.sanchay.los.model.ApplicationStatus;
import com.sanchay.los.model.EligibilityResult;
import com.sanchay.los.model.LoanApplication;
import com.sanchay.los.model.Product;
import com.sanchay.los.model.RequestContext;
import com.sanchay.los.model.exception.ValidationException;
import com.sanchay.los.model.input.ApplicationInput;
import com.sanchay.los.service.ApplicationService;
import com.sanchay.los.service.CreditApprovalService;
import com.sanchay.los.service.DisbursementService;
import com.sanchay.los.service.EmiCalculator;
import com.sanchay.los.service.ReconciliationService;
import com.sanchay.los.service.ReviewService;
import com.sanchay.los.web.dto.Requests;
import com.sanchay.los.web.dto.Views;
import com.sanchay.los.web.security.CurrentUser;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/applications")
@Tag(name = "Applications")
public class ApplicationController {
    private final ApplicationService applications;
    private final ReviewService reviews;
    private final CreditApprovalService credit;
    private final DisbursementService disbursements;
    private final ReconciliationService reconciliation;
    private final CurrentUser currentUser;

    public ApplicationController(ApplicationService applications, ReviewService reviews, CreditApprovalService credit,
                                 DisbursementService disbursements, ReconciliationService reconciliation, CurrentUser currentUser) {
        this.applications = applications;
        this.reviews = reviews;
        this.credit = credit;
        this.disbursements = disbursements;
        this.reconciliation = reconciliation;
        this.currentUser = currentUser;
    }

    @GetMapping
    public Views.PageView<Views.ApplicationListItem> list(@RequestParam(required = false) Product product,
                                                          @RequestParam(required = false) String status,
                                                          @RequestParam(required = false) String branch,
                                                          @RequestParam(required = false) Long customerId,
                                                          @RequestParam(required = false) String q,
                                                          @RequestParam(required = false) LocalDate from,
                                                          @RequestParam(required = false) LocalDate to,
                                                          @RequestParam(required = false) Boolean creditApproved,
                                                          @RequestParam(defaultValue = "createdAt") String sort,
                                                          @RequestParam(defaultValue = "desc") String dir,
                                                          @RequestParam(defaultValue = "0") int page,
                                                          @RequestParam(defaultValue = "20") int size) {
        List<ApplicationStatus> statuses = status == null || status.isBlank() ? null : Arrays.stream(status.split(","))
                .map(s -> ApplicationStatus.valueOf(s.trim().toUpperCase(Locale.ROOT))).toList();
        var result = applications.search(new LoanApplicationDao.Filter(product, statuses, branch, customerId, q, from, to,
                null, sort, !"asc".equalsIgnoreCase(dir)), page, size);
        var items = result.items().stream()
                .filter(a -> creditApproved == null || a.isCreditApproved() == creditApproved)
                .map(Views.ApplicationListItem::of).toList();
        return new Views.PageView<>(items, creditApproved == null ? result.total() : items.size(), result.page(), result.size(),
                result.totalPages());
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasRole('LOAN_OFFICER')")
    public Views.ApplicationDetail create(@Valid @RequestBody Requests.ApplicationRequest body, HttpServletRequest request) {
        RequestContext ctx = currentUser.context(request);
        LoanApplication a = applications.createDraft(toInput(body), ctx);
        return detail(a, ctx);
    }

    @GetMapping("/{id}")
    public Views.ApplicationDetail get(@PathVariable long id, HttpServletRequest request) {
        return detail(applications.get(id), currentUser.context(request));
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasRole('LOAN_OFFICER')")
    public Views.ApplicationDetail update(@PathVariable long id, @Valid @RequestBody Requests.ApplicationRequest body,
                                          HttpServletRequest request) {
        RequestContext ctx = currentUser.context(request);
        if (body.version() == null) {
            throw ValidationException.field("version", "The version you edited is required (reload and try again)");
        }
        return detail(applications.updateDraft(id, toInput(body), body.version(), ctx), ctx);
    }

    @PostMapping("/{id}/submit")
    @PreAuthorize("hasRole('LOAN_OFFICER')")
    public Map<String, Object> submit(@PathVariable long id, HttpServletRequest request) {
        RequestContext ctx = currentUser.context(request);
        ApplicationService.SubmissionOutcome out = applications.submit(id, ctx);
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("application", detail(out.application(), ctx));
        m.put("eligible", out.result().eligible());
        m.put("checks", out.result().checks());
        m.put("violations", out.result().violations());
        return m;
    }

    @PostMapping("/{id}/review")
    @PreAuthorize("hasRole('REVIEWER')")
    public Views.ApplicationDetail review(@PathVariable long id, @Valid @RequestBody Requests.Decision body, HttpServletRequest request) {
        RequestContext ctx = currentUser.context(request);
        LoanApplication a = "APPROVE".equals(body.decision()) ? reviews.approve(id, body.reason(), ctx) : reviews.reject(id, body.reason(), ctx);
        return detail(a, ctx);
    }

    @PostMapping("/{id}/credit-approval")
    @PreAuthorize("hasRole('CREDIT_OFFICER')")
    public Views.ApplicationDetail creditApproval(@PathVariable long id, @Valid @RequestBody Requests.Decision body,
                                                  HttpServletRequest request) {
        RequestContext ctx = currentUser.context(request);
        LoanApplication a = "APPROVE".equals(body.decision()) ? credit.submit(id, body.reason(), ctx).application()
                : credit.reject(id, body.reason(), ctx);
        return detail(a, ctx);
    }

    /** Idempotency-Key makes double clicks and network retries return the first result. */
    @PostMapping("/{id}/disburse")
    @PreAuthorize("hasRole('DISBURSEMENT_OFFICER')")
    public ResponseEntity<Map<String, Object>> disburse(@PathVariable long id, @RequestBody(required = false) Requests.Disburse body,
                                                        @RequestHeader(value = "Idempotency-Key", required = false) String key,
                                                        HttpServletRequest request) {
        RequestContext ctx = currentUser.context(request);
        LoanApplication current = applications.get(id);
        if (body != null && body.confirmLast4() != null) {
            String number = current.getApplicationNumber();
            if (!number.endsWith(body.confirmLast4())) {
                throw ValidationException.field("confirmLast4", "Type the last 4 digits of " + number + " to confirm");
            }
        }
        var out = disbursements.disburse(id, new DisbursementService.DisburseRequest(body == null ? null : body.amount(),
                body == null ? null : body.reference()), key, ctx);
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("replayed", out.replayed());
        m.put("receipt", disbursements.receipt(id));
        m.put("application", detail(out.application(), ctx));
        return ResponseEntity.status(out.replayed() ? HttpStatus.OK : HttpStatus.CREATED).body(m);
    }

    @GetMapping("/{id}/history")
    public List<Views.HistoryView> history(@PathVariable long id) {
        return applications.history(id).stream().map(Views.HistoryView::of).toList();
    }

    @GetMapping("/{id}/schedule")
    public EmiCalculator.Schedule schedule(@PathVariable long id) {
        return applications.repaymentSchedule(applications.get(id));
    }

    @GetMapping("/{id}/documents")
    public List<Map<String, Object>> documents(@PathVariable long id) {
        List<Map<String, Object>> out = new ArrayList<>();
        credit.documents(id).forEach(d -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", d.documentId());
            m.put("type", d.docType());
            m.put("fileName", d.fileName());
            m.put("sizeBytes", d.sizeBytes());
            m.put("createdAt", d.createdAt());
            m.put("createdBy", d.createdBy());
            m.put("url", "/api/v1/applications/" + id + "/form.pdf");
            out.add(m);
        });
        disbursements.findByApplication(id).ifPresent(d -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", d.disbursementId());
            m.put("type", "DISBURSEMENT_RECEIPT");
            m.put("fileName", "receipt-" + applications.get(id).getApplicationNumber().replace('/', '-') + ".pdf");
            m.put("createdAt", d.disbursedAt());
            m.put("createdBy", d.disbursedBy());
            m.put("url", "/api/v1/applications/" + id + "/receipt.pdf");
            out.add(m);
        });
        return out;
    }

    @GetMapping("/{id}/receipt")
    public DisbursementService.Receipt receipt(@PathVariable long id) {
        return disbursements.receipt(id);
    }

    @GetMapping("/{id}/core-banking")
    public ResponseEntity<?> coreBanking(@PathVariable long id) {
        return reconciliation.coreRecord(id).<ResponseEntity<?>>map(ResponseEntity::ok)
                .orElse(ResponseEntity.noContent().build());
    }

    @GetMapping("/{id}/alerts")
    public List<?> alerts(@PathVariable long id) {
        return reconciliation.alertsFor(id);
    }

    @GetMapping(value = "/{id}/form.pdf", produces = MediaType.APPLICATION_PDF_VALUE)
    public ResponseEntity<byte[]> form(@PathVariable long id, @RequestParam(defaultValue = "false") boolean download) {
        LoanApplication a = applications.get(id);
        return pdf(credit.applicationForm(id), "application-form-" + a.getApplicationNumber().replace('/', '-') + ".pdf", download);
    }

    @GetMapping(value = "/{id}/receipt.pdf", produces = MediaType.APPLICATION_PDF_VALUE)
    public ResponseEntity<byte[]> receiptPdf(@PathVariable long id, @RequestParam(defaultValue = "false") boolean download) {
        LoanApplication a = applications.get(id);
        return pdf(disbursements.receiptPdf(id), "receipt-" + a.getApplicationNumber().replace('/', '-') + ".pdf", download);
    }

    static ResponseEntity<byte[]> pdf(byte[] bytes, String name, boolean download) {
        ContentDisposition cd = (download ? ContentDisposition.attachment() : ContentDisposition.inline()).filename(name).build();
        return ResponseEntity.ok().contentType(MediaType.APPLICATION_PDF).header(HttpHeaders.CONTENT_DISPOSITION, cd.toString())
                .header(HttpHeaders.CACHE_CONTROL, "no-store").body(bytes);
    }

    private Views.ApplicationDetail detail(LoanApplication a, RequestContext ctx) {
        boolean hasForm = !credit.documents(a.getApplicationId()).isEmpty();
        List<String> blocked = new ArrayList<>();
        List<String> actions = Views.allowedActions(a, ctx, hasForm, blocked);
        var d = a.getStatus().isDisbursedOrLater() ? disbursements.findByApplication(a.getApplicationId()).orElse(null) : null;
        return new Views.ApplicationDetail(a.getApplicationId(), a.getApplicationNumber(), a.getCustomerId(), a.getCustomerCode(),
                a.getCustomerName(), a.getProduct().name(), a.getBranchCode(), a.getBranchName(), a.getRequestedAmount(),
                a.getTenureMonths(), a.getMonthlyIncome(), a.getExistingMonthlyObligations(), a.getCoBorrowerName(),
                a.getCoBorrowerRelation(), a.getAnnualInterestRate(), a.getProposedEmi(), a.getFoirPercentage(), a.getEligible(),
                applications.violations(a), applications.storedChecks(a), a.getRuleSnapshotJson(), a.getStatus().name(),
                a.getStatus().label(), a.getRejectionStage() == null ? null : a.getRejectionStage().name(), a.getCreatedAt(),
                a.getCreatedBy(), a.getUpdatedAt(), a.getSubmittedAt(), a.getSubmittedBy(), a.getDecidedAt(), a.getReviewerCode(),
                a.getDecisionReason(), a.getCreditApprovedBy(), a.getCreditApprovedAt(), a.getCreditDecisionReason(),
                a.getApprovedAmount(), a.getCorePushAttempts(), a.getCorePushLastError(), a.getVersion(), hasForm,
                Views.DisbursementView.of(d), actions, blocked);
    }

    private static ApplicationInput toInput(Requests.ApplicationRequest b) {
        return new ApplicationInput(b.customerId(), b.product(), b.branchCode(), b.requestedAmount(), b.tenureMonths(),
                b.monthlyIncome(), b.existingMonthlyObligations(), b.coBorrowerName(), b.coBorrowerRelation());
    }
}
