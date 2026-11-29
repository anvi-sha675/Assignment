package com.sanchay.los;

import com.sanchay.los.model.ApplicationStatus;
import com.sanchay.los.model.Customer;
import com.sanchay.los.model.LoanApplication;
import com.sanchay.los.model.Product;
import com.sanchay.los.model.Role;
import com.sanchay.los.model.UtilityName;
import com.sanchay.los.model.exception.AuthenticationException;
import com.sanchay.los.model.exception.AuthorizationException;
import com.sanchay.los.model.exception.BusinessRuleException;
import com.sanchay.los.model.exception.ConcurrencyException;
import com.sanchay.los.model.exception.DuplicateResourceException;
import com.sanchay.los.model.exception.InvalidStateTransitionException;
import com.sanchay.los.model.exception.NotFoundException;
import com.sanchay.los.model.exception.ValidationException;
import com.sanchay.los.model.input.ApplicationInput;
import com.sanchay.los.model.input.CalculatorInput;
import com.sanchay.los.model.input.CustomerInput;
import com.sanchay.los.service.DisbursementService;
import com.sanchay.los.service.FaultInjector;
import com.sanchay.los.service.UserService;
import com.sanchay.los.support.IntegrationTestBase;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Secondary paths of the services and DAOs: edits, dashboards, settings, users, alerts, receipts, errors. */
class ServicePathsIntegrationTest extends IntegrationTestBase {

    @Test
    @DisplayName("Dashboard aggregates every stage, attention list, trend, funnel and rejection reasons")
    void dashboard() {
        LoanApplication exit = creditApproved(customer());
        disburse(exit);
        LoanApplication stuck = creditApproved(customer());
        disburse(stuck);
        core.faultInjector().arm(FaultInjector.Point.CORE_PUSH);
        core.corePushUtility().runCycle(com.sanchay.los.model.TriggerType.MANUAL, "T");
        core.corePushUtility().runCycle(com.sanchay.los.model.TriggerType.MANUAL, "T");
        LoanApplication overdue = eligibleDraft(customer());
        submit(overdue);
        exec("UPDATE loan_application SET submitted_at = ? WHERE application_id = ?", LocalDateTime.of(TODAY.minusDays(5), LocalTime.NOON),
                overdue.getApplicationId());
        LoanApplication pendingCredit = eligibleDraft(customer());
        submit(pendingCredit);
        core.reviewService().approve(pendingCredit.getApplicationId(), null, rv);
        LoanApplication ready = creditApproved(customer());
        submit(draft(customer(), Product.PERSONAL, "40000", 12, "30000", "0"));

        var d = core.dashboardService().load();
        assertThat(d.businessDate()).isEqualTo(TODAY);
        assertThat(d.pipeline()).extracting("status").contains("EXIT", "UNDER_REVIEW", "APPROVED", "REJECTED", "CORE_BANKING_PUSH");
        assertThat(d.attention().get("overdueReviews")).singleElement().satisfies(i -> assertThat(i.daysWaiting()).isEqualTo(5));
        assertThat(d.attention().get("creditApprovalsPending")).extracting("applicationId").containsExactly(pendingCredit.getApplicationId());
        assertThat(d.attention().get("approvedNotDisbursed")).extracting("applicationId").containsExactly(ready.getApplicationId());
        assertThat(d.attention().get("corePushFailures")).hasSize(1);
        assertThat(d.trend()).hasSize(30).last().satisfies(p -> assertThat(p.count()).isEqualTo(2));
        assertThat(d.funnel()).extracting("name").contains("Created", "Disbursed", "Pushed to core");
        assertThat(d.rejectionReasons()).extracting("name").contains("AMOUNT_RANGE");
        assertThat(d.activity()).isNotEmpty();
    }

    @Test
    @DisplayName("Customer update keeps KYC when blank, rejects stale versions and duplicates")
    void customerUpdates() {
        Customer c = customer("Edit Me", LocalDate.of(1991, 4, 4));
        Customer other = customer("Other Person", LocalDate.of(1992, 5, 5));
        String newMobile = uniqueMobile();
        Customer u = core.customerService().update(c.getCustomerId(), new CustomerInput("Edited Name", c.getDateOfBirth(), newMobile,
                "edited@example.in", "2 New Road", "Flat 9", "Pune", "Maharashtra", "411002", null, null), c.getVersion(), lo);
        assertThat(u.getFullName()).isEqualTo("Edited Name");
        assertThat(u.getPan()).isEqualTo(c.getPan());
        assertThat(u.getAadhaarLast4()).isEqualTo(c.getAadhaarLast4());
        assertThat(core.customerService().revealKyc(c.getCustomerId(), auditor).aadhaar()).isNotBlank();
        assertThatThrownBy(() -> core.customerService().update(c.getCustomerId(), new CustomerInput("Edited Again", c.getDateOfBirth(),
                newMobile, null, "2 New Road", null, "Pune", "Maharashtra", "411002", null, null), c.getVersion(), lo))
                .isInstanceOf(ConcurrencyException.class);
        assertThatThrownBy(() -> core.customerService().update(c.getCustomerId(), new CustomerInput("Edited Again", c.getDateOfBirth(),
                other.getMobile(), null, "2 New Road", null, "Pune", "Maharashtra", "411002", null, null), u.getVersion(), lo))
                .isInstanceOf(DuplicateResourceException.class).hasMessageContaining("no active application");
        assertThatThrownBy(() -> core.customerService().create(new CustomerInput("Pan Clash", LocalDate.of(1990, 1, 1), uniqueMobile(),
                null, "1 Road", null, "Pune", "Maharashtra", "411001", other.getPan(), uniqueAadhaar()), lo))
                .isInstanceOf(DuplicateResourceException.class).hasMessageContaining("PAN");
        assertThat(core.customerService().getByCode(c.getCustomerCode().toLowerCase()).getCustomerId()).isEqualTo(c.getCustomerId());
        assertThat(core.customerService().search(null, -1, 0).items()).hasSize(2);
        assertThatThrownBy(() -> core.customerService().get(999_999)).isInstanceOf(NotFoundException.class);
        assertThatThrownBy(() -> core.customerService().create(new CustomerInput("1", null, "123", "bad", "", null, "9", "", "012345",
                "bad", "123"), lo)).isInstanceOf(ValidationException.class)
                .satisfies(e -> assertThat(((ValidationException) e).fieldErrors()).containsKeys("fullName", "dateOfBirth", "mobile",
                        "email", "addressLine1", "city", "state", "pinCode", "pan", "aadhaar"));
        assertThatThrownBy(() -> core.customerService().create(customerInput("Not Allowed", LocalDate.of(1990, 1, 1), uniqueMobile()), rv))
                .isInstanceOf(AuthorizationException.class);
    }

    @Test
    @DisplayName("Draft edit, product switch, calculator preview, schedule and lookups")
    void applicationPaths() {
        Customer c = customer();
        LoanApplication a = eligibleDraft(c);
        LoanApplication edited = core.applicationService().updateDraft(a.getApplicationId(), new ApplicationInput(c.getCustomerId(),
                Product.EDUCATION, "BR002", new BigDecimal("200000"), 36, new BigDecimal("50000"), BigDecimal.ZERO, null, null),
                a.getVersion(), lo);
        assertThat(edited.getProduct()).isEqualTo(Product.EDUCATION);
        assertThat(edited.getBranchName()).isEqualTo("Bengaluru Koramangala");
        assertThatThrownBy(() -> core.applicationService().updateDraft(a.getApplicationId(), input(c.getCustomerId(), Product.EDUCATION,
                "200000", 36, "50000", "0"), a.getVersion(), lo)).isInstanceOf(ConcurrencyException.class);
        assertThatThrownBy(() -> core.applicationService().updateDraft(a.getApplicationId(), input(customer().getCustomerId(),
                Product.EDUCATION, "200000", 36, "50000", "0"), edited.getVersion(), lo)).isInstanceOf(ValidationException.class);
        assertThat(core.applicationService().getByNumber(edited.getApplicationNumber().toLowerCase()).getApplicationId())
                .isEqualTo(a.getApplicationId());
        assertThat(core.applicationService().storedChecks(edited)).isEmpty();
        assertThat(core.applicationService().repaymentSchedule(edited).rows()).hasSize(36);
        assertThat(core.applicationService().branches()).hasSize(5);
        var preview = core.applicationService().preview(new CalculatorInput(Product.PERSONAL, new BigDecimal("100000"), 12,
                new BigDecimal("30000"), new BigDecimal("5000"), false, c.getCustomerId(), null));
        assertThat(preview.emi()).isEqualByComparingTo("8884.88");
        assertThat(preview.checks()).extracting("ruleCode").contains("AGE_RANGE");
        assertThatThrownBy(() -> core.applicationService().preview(new CalculatorInput(null, null, null, null, null, null, null, null)))
                .isInstanceOf(ValidationException.class);
        assertThatThrownBy(() -> core.applicationService().createDraft(new ApplicationInput(c.getCustomerId(), Product.PERSONAL, "BR999",
                new BigDecimal("100000"), 12, new BigDecimal("30000"), BigDecimal.ZERO, null, null), lo)).isInstanceOf(ValidationException.class);
        assertThatThrownBy(() -> core.applicationService().createDraft(new ApplicationInput(999_999L, Product.PERSONAL, "BR001",
                new BigDecimal("100000"), 12, new BigDecimal("30000"), BigDecimal.ZERO, null, null), lo)).isInstanceOf(ValidationException.class);
        assertThatThrownBy(() -> core.applicationService().createDraft(new ApplicationInput(c.getCustomerId(), Product.PERSONAL, "BR001",
                new BigDecimal("100000.555"), 12, new BigDecimal("30000"), BigDecimal.ZERO, "X", "COUSIN"), lo))
                .isInstanceOf(ValidationException.class)
                .satisfies(e -> assertThat(((ValidationException) e).fieldErrors()).containsKeys("requestedAmount", "coBorrowerName", "coBorrowerRelation"));
        assertThatThrownBy(() -> core.applicationService().get(999_999)).isInstanceOf(NotFoundException.class);
    }

    @Test
    @DisplayName("Receipts, idempotency key misuse, manual reference format, credit stage guards")
    void disbursementPaths() {
        LoanApplication a = creditApproved(customer());
        assertThatThrownBy(() -> core.disbursementService().receipt(a.getApplicationId())).isInstanceOf(NotFoundException.class);
        core.disbursementService().disburse(a.getApplicationId(), null, "key-reuse-test-1", dO);
        LoanApplication b = creditApproved(customer());
        assertThatThrownBy(() -> core.disbursementService().disburse(b.getApplicationId(), null, "key-reuse-test-1", dO))
                .isInstanceOf(BusinessRuleException.class).hasMessageContaining("Idempotency-Key");
        assertThatThrownBy(() -> core.disbursementService().disburse(b.getApplicationId(), null, "bad key!", dO))
                .isInstanceOf(ValidationException.class);
        assertThatThrownBy(() -> core.disbursementService().disburse(b.getApplicationId(),
                new DisbursementService.DisburseRequest(null, "x"), null, dO)).isInstanceOf(ValidationException.class);
        var receipt = core.disbursementService().receipt(a.getApplicationId());
        assertThat(receipt.amount()).isEqualByComparingTo("100000.00");
        assertThat(new String(core.disbursementService().receiptPdf(a.getApplicationId()), 0, 5)).isEqualTo("%PDF-");
        assertThat(core.creditApprovalService().documents(a.getApplicationId())).hasSize(1);
        assertThatThrownBy(() -> core.creditApprovalService().reject(a.getApplicationId(), "Too late for this one", co))
                .isInstanceOf(InvalidStateTransitionException.class);
        LoanApplication c = eligibleDraft(customer());
        assertThatThrownBy(() -> core.creditApprovalService().applicationForm(c.getApplicationId())).isInstanceOf(NotFoundException.class);
        var sameReviewer = ctx(dO.userCode(), Role.REVIEWER);
        submit(c);
        core.reviewService().approve(c.getApplicationId(), null, sameReviewer);
        core.creditApprovalService().submit(c.getApplicationId(), null, co);
        assertThatThrownBy(() -> core.disbursementService().disburse(c.getApplicationId(), null, null, dO))
                .isInstanceOf(AuthorizationException.class).hasMessageContaining("reviewed");
    }

    @Test
    @DisplayName("Settings, schedule, alerts, audit search, product history and scheduler status")
    void adminPaths() throws Exception {
        assertThatThrownBy(() -> core.settingsService().setBusinessDate(null, admin)).isInstanceOf(ValidationException.class);
        assertThatThrownBy(() -> core.settingsService().setBusinessDate(LocalDate.of(1990, 1, 1), admin)).isInstanceOf(ValidationException.class);
        assertThat(core.settingsService().setBusinessDate(TODAY.plusDays(3), admin).overridden()).isTrue();
        assertThat(core.settingsService().resetBusinessDate(admin).businessDate()).isEqualTo(TODAY);
        assertThatThrownBy(() -> core.settingsService().updateSchedule("25:00", 15, admin)).isInstanceOf(ValidationException.class);
        assertThatThrownBy(() -> core.settingsService().updateSchedule("09:00", 1, admin)).isInstanceOf(ValidationException.class);
        var sched = core.settingsService().updateSchedule("07:30", 20, admin);
        assertThat(sched.overdueRunTime()).hasToString("07:30");
        assertThat(sched.corePushIntervalSeconds()).isEqualTo(20);
        core.settingsService().updateSchedule("09:00", 15, admin);

        LoanApplication a = eligibleDraft(customer());
        submit(a);
        exec("UPDATE loan_application SET submitted_at = ? WHERE application_id = ?", LocalDateTime.of(TODAY.minusDays(4), LocalTime.NOON), a.getApplicationId());
        core.overdueUtility().run(com.sanchay.los.model.TriggerType.MANUAL, "T");
        var alerts = core.reconciliationService().alerts(10);
        assertThat(alerts).hasSize(1);
        assertThat(core.reconciliationService().alertsFor(a.getApplicationId())).hasSize(1);
        core.reconciliationService().acknowledgeAlert(alerts.get(0).alertId(), rv);
        assertThatThrownBy(() -> core.reconciliationService().acknowledgeAlert(alerts.get(0).alertId(), rv)).isInstanceOf(NotFoundException.class);
        assertThat(core.reconciliationService().coreRecords(0, 10).total()).isZero();

        assertThat(core.auditService().search(admin, "BUSINESS_DATE_CHANGE", null, TODAY.minusDays(1), TODAY.plusDays(1), 0, 10).total())
                .isGreaterThanOrEqualTo(1);
        assertThat(core.auditService().eventTypes(auditor)).contains("SCHEDULE_CHANGE");
        assertThatThrownBy(() -> core.auditService().search(lo, null, null, null, null, 0, 10)).isInstanceOf(AuthorizationException.class);
        assertThat(core.productConfigService().historyAll()).containsKeys(Product.PERSONAL, Product.EDUCATION);

        var status = core.scheduler().status(UtilityName.OVERDUE_REVIEW);
        assertThat(status.recentRuns()).isNotEmpty();
        assertThat(core.scheduler().status(UtilityName.CORE_DATA_PUSH).schedule()).contains("seconds");
        assertThat(core.scheduler().exportFiles()).isNotEmpty();
        assertThat(core.scheduler().exportFile("../../etc/passwd")).isEmpty();
        assertThat(core.scheduler().exportFile(core.scheduler().exportFiles().get(0).name())).isPresent();
        assertThat(core.scheduler().corePushHealthy()).isTrue();
    }

    @Test
    @DisplayName("Users: list, update, self-demotion guard, disabled account, demo seeding")
    void userPaths() {
        UserService users = core.userService();
        users.seedDemoUsers("Lending#Desk2026");
        assertThat(users.list(admin)).extracting("userCode").contains("LO.ANITA", "RV.MEERA", "ADMIN");
        var adminCtx = ctx("ADMIN", Role.ADMIN);
        var ravi = users.find("LO.RAVI");
        var updated = users.update("LO.RAVI", new UserService.UserInput("LO.RAVI", "Ravi K", "BR003", EnumSet.of(Role.LOAN_OFFICER), false),
                ravi.version(), adminCtx);
        assertThat(updated.active()).isFalse();
        assertThatThrownBy(() -> users.authenticate("LO.RAVI", "Lending#Desk2026", "ip", "ua"))
                .isInstanceOf(AuthenticationException.class).hasMessage(UserService.SIGN_IN_FAILED);
        assertThat(count("SELECT COUNT(*) FROM audit_log WHERE event_type = 'LOGIN_FAILURE' AND details = 'Inactive account'"))
                .isEqualTo(1);
        assertThatThrownBy(() -> users.update("ADMIN", new UserService.UserInput("ADMIN", "Admin", null, EnumSet.of(Role.AUDITOR), true),
                users.find("ADMIN").version(), adminCtx)).isInstanceOf(ValidationException.class);
        assertThatThrownBy(() -> users.update("LO.RAVI", new UserService.UserInput("LO.RAVI", "Ravi K", "BR003", EnumSet.of(Role.LOAN_OFFICER), true),
                ravi.version(), adminCtx)).isInstanceOf(ConcurrencyException.class);
        assertThatThrownBy(() -> users.authenticate("NOBODY", "x", "ip", "ua")).isInstanceOf(AuthenticationException.class);
        assertThatThrownBy(() -> users.changePassword("LO.ANITA", "wrong", "New#Password2026", lo)).isInstanceOf(ValidationException.class);
        assertThatThrownBy(() -> users.changePassword("LO.ANITA", "Lending#Desk2026", "Lending#Desk2026", lo)).isInstanceOf(ValidationException.class);
        assertThat(users.authenticate("lo.anita", "Lending#Desk2026", "ip", "ua").roles()).containsExactly(Role.LOAN_OFFICER);
        assertThatThrownBy(() -> users.find("NOBODY")).isInstanceOf(NotFoundException.class);
    }

    @Test
    @DisplayName("Report service: list, unknown report, bad export format, explicit filters")
    void reportPaths() {
        LoanApplication a = creditApproved(customer());
        disburse(a);
        assertThat(core.reportService().list()).hasSize(8);
        assertThatThrownBy(() -> core.reportService().run("NOPE", Map.of(), null, null, 0, 10)).isInstanceOf(NotFoundException.class);
        assertThatThrownBy(() -> core.reportService().export("R6_REPEAT_APPLICANTS", new HashMap<>(), null, null, "pdf", admin))
                .isInstanceOf(ValidationException.class);
        assertThatThrownBy(() -> core.reportService().run("R3A_DISBURSEMENT_SUMMARY", Map.of("granularity", "WEEKLY"), null, null, 0, 10))
                .isInstanceOf(ValidationException.class);
        assertThatThrownBy(() -> core.reportService().run("R1_APPLICATION_REGISTER", Map.of("branch", "X1"), null, null, 0, 10))
                .isInstanceOf(ValidationException.class);
        var monthly = core.reportService().run("R3A_DISBURSEMENT_SUMMARY", Map.of(), null, null, 0, 10);
        assertThat(monthly.rows()).singleElement().satisfies(r -> assertThat(r.get("period")).isEqualTo("2026-11"));
        var r4 = core.reportService().run("R4_OVERDUE_REVIEWS", Map.of("asOf", "2026-12-31"), null, null, 0, 10);
        assertThat(r4.parameters()).extracting("name").contains("asOf", "thresholdDays");
        var r1 = core.reportService().run("R1_APPLICATION_REGISTER", Map.of("product", "personal", "status", "disbursed",
                "branch", "BR001", "from", "2026-11-01", "to", "2026-11-30"), "customerName", false, 0, 10);
        assertThat(r1.totalRows()).isEqualTo(1);
        assertThat(r1.rows().get(0).get("status")).isEqualTo(ApplicationStatus.DISBURSED.name());
        var xlsx = core.reportService().export("R1_APPLICATION_REGISTER", new HashMap<>(), null, null, "xlsx", admin);
        assertThat(xlsx.fileName()).endsWith(".xlsx");
    }
}
