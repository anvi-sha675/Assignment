package com.sanchay.los.web.controller;

import com.sanchay.los.config.LosProperties;
import com.sanchay.los.model.AppUser;
import com.sanchay.los.model.AuditEvent;
import com.sanchay.los.model.PageResult;
import com.sanchay.los.model.Product;
import com.sanchay.los.model.ProductRules;
import com.sanchay.los.model.exception.BusinessRuleException;
import com.sanchay.los.model.exception.ValidationException;
import com.sanchay.los.service.AuditService;
import com.sanchay.los.service.FaultInjector;
import com.sanchay.los.service.ProductConfigService;
import com.sanchay.los.service.SystemSettingsService;
import com.sanchay.los.service.UserService;
import com.sanchay.los.web.dto.Requests;
import com.sanchay.los.web.dto.Views;
import com.sanchay.los.web.security.CurrentUser;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Admin: product rules, business date, utility schedule, users, audit log, demo fault injection. */
@RestController
@RequestMapping("/api/v1/admin")
@Tag(name = "Administration")
public class AdminController {
    private final ProductConfigService productConfig;
    private final SystemSettingsService settings;
    private final UserService users;
    private final AuditService audit;
    private final FaultInjector faults;
    private final CurrentUser currentUser;
    private final LosProperties props;

    public AdminController(ProductConfigService productConfig, SystemSettingsService settings, UserService users,
                           AuditService audit, FaultInjector faults, CurrentUser currentUser, LosProperties props) {
        this.productConfig = productConfig;
        this.settings = settings;
        this.users = users;
        this.audit = audit;
        this.faults = faults;
        this.currentUser = currentUser;
        this.props = props;
    }

    @GetMapping("/product-config")
    @PreAuthorize("hasAnyRole('ADMIN','AUDITOR')")
    public Map<String, Object> productConfig() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("current", productConfig.currentAll());
        m.put("history", productConfig.historyAll());
        return m;
    }

    @PutMapping("/product-config/{product}")
    @PreAuthorize("hasRole('ADMIN')")
    public ProductRules updateProductConfig(@PathVariable Product product, @Valid @RequestBody Requests.ProductRules b,
                                            HttpServletRequest request) {
        return productConfig.update(product, new ProductConfigService.RulesInput(b.minAmount(), b.maxAmount(),
                b.minTenureMonths(), b.maxTenureMonths(), b.minMonthlyIncome(), b.annualInterestRate(), b.maxFoirPercent(),
                b.coBorrowerAllowed(), b.minAgeYears(), b.maxAgeYears(), b.changeReason()), currentUser.context(request));
    }

    @GetMapping("/business-date")
    public SystemSettingsService.BusinessDateInfo businessDate() {
        return settings.businessDate();
    }

    @PutMapping("/business-date")
    @PreAuthorize("hasRole('ADMIN')")
    public SystemSettingsService.BusinessDateInfo setBusinessDate(@Valid @RequestBody Requests.BusinessDate b, HttpServletRequest request) {
        return settings.setBusinessDate(b.businessDate(), currentUser.context(request));
    }

    @DeleteMapping("/business-date")
    @PreAuthorize("hasRole('ADMIN')")
    public SystemSettingsService.BusinessDateInfo resetBusinessDate(HttpServletRequest request) {
        return settings.resetBusinessDate(currentUser.context(request));
    }

    @GetMapping("/schedule")
    public SystemSettingsService.Schedule schedule() {
        return settings.schedule();
    }

    @PutMapping("/schedule")
    @PreAuthorize("hasRole('ADMIN')")
    public SystemSettingsService.Schedule updateSchedule(@Valid @RequestBody Requests.Schedule b, HttpServletRequest request) {
        return settings.updateSchedule(b.overdueRunTime(), b.corePushIntervalSeconds(), currentUser.context(request));
    }

    @GetMapping("/users")
    @PreAuthorize("hasAnyRole('ADMIN','AUDITOR')")
    public List<Map<String, Object>> users(HttpServletRequest request) {
        return users.list(currentUser.context(request)).stream().map(AdminController::userView).toList();
    }

    @PostMapping("/users")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasRole('ADMIN')")
    public Map<String, Object> createUser(@Valid @RequestBody Requests.UserRequest b, HttpServletRequest request) {
        if (b.temporaryPassword() == null || b.temporaryPassword().isBlank()) {
            throw ValidationException.field("temporaryPassword", "Set a temporary password (the user must change it at first sign-in)");
        }
        return userView(users.create(new UserService.UserInput(b.userCode(), b.fullName(), b.branchCode(), b.roles(), true),
                b.temporaryPassword(), currentUser.context(request)));
    }

    @PutMapping("/users/{code}")
    @PreAuthorize("hasRole('ADMIN')")
    public Map<String, Object> updateUser(@PathVariable String code, @Valid @RequestBody Requests.UserRequest b,
                                          HttpServletRequest request) {
        return userView(users.update(code, new UserService.UserInput(code, b.fullName(), b.branchCode(), b.roles(),
                b.active() == null || b.active()), b.version() == null ? -1 : b.version(), currentUser.context(request)));
    }

    @PostMapping("/users/{code}/reset-password")
    @PreAuthorize("hasRole('ADMIN')")
    public Map<String, Object> resetPassword(@PathVariable String code, @Valid @RequestBody Requests.ResetPassword b,
                                             HttpServletRequest request) {
        users.resetPassword(code, b.temporaryPassword(), currentUser.context(request));
        return Map.of("reset", code);
    }

    @GetMapping("/audit-log")
    @PreAuthorize("hasAnyRole('ADMIN','AUDITOR')")
    public Views.PageView<AuditEvent> auditLog(@RequestParam(required = false) String type, @RequestParam(required = false) String user,
                                               @RequestParam(required = false) LocalDate from, @RequestParam(required = false) LocalDate to,
                                               @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "50") int size,
                                               HttpServletRequest request) {
        PageResult<AuditEvent> r = audit.search(currentUser.context(request), type, user, from, to, Math.max(0, page),
                Math.min(Math.max(size, 1), 200));
        return new Views.PageView<>(r.items(), r.total(), r.page(), r.size(), r.totalPages());
    }

    @GetMapping("/audit-log/types")
    @PreAuthorize("hasAnyRole('ADMIN','AUDITOR')")
    public List<String> auditTypes(HttpServletRequest request) {
        return audit.eventTypes(currentUser.context(request));
    }

    /** Demo profile only: arms a one-shot failure after the first insert of the next disbursement / submission / push. */
    @PostMapping("/fault-injection")
    @PreAuthorize("hasRole('ADMIN')")
    public Map<String, Object> faultInjection(@Valid @RequestBody Requests.FaultInjection b, HttpServletRequest request) {
        if (!props.isDemo()) {
            throw new BusinessRuleException("FAULT_INJECTION_DISABLED", "Fault injection is only available in the demo profile");
        }
        if ("NONE".equals(b.point())) {
            faults.disarm();
        } else {
            faults.arm(FaultInjector.Point.valueOf(b.point()));
        }
        audit.record(AuditService.FAULT_INJECTION, currentUser.context(request), "fault/" + b.point(),
                "NONE".equals(b.point()) ? "Disarmed" : "Armed for the next operation", true);
        return Map.of("armed", faults.armedPoint().map(Enum::name).orElse("NONE"));
    }

    private static Map<String, Object> userView(AppUser u) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("userCode", u.userCode());
        m.put("fullName", u.fullName());
        m.put("branchCode", u.branchCode());
        m.put("roles", u.roles());
        m.put("active", u.active());
        m.put("mustChangePassword", u.mustChangePassword());
        m.put("failedAttempts", u.failedAttempts());
        m.put("lockedUntil", u.lockedUntil());
        m.put("lastLoginAt", u.lastLoginAt());
        m.put("version", u.version());
        return m;
    }
}
