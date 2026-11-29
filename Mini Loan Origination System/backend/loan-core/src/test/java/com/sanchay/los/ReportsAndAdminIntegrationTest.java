package com.sanchay.los;

import com.sanchay.los.model.ApplicationStatus;
import com.sanchay.los.model.AppUser;
import com.sanchay.los.model.Customer;
import com.sanchay.los.model.LoanApplication;
import com.sanchay.los.model.Product;
import com.sanchay.los.model.Role;
import com.sanchay.los.model.exception.AuthenticationException;
import com.sanchay.los.model.exception.DuplicateResourceException;
import com.sanchay.los.model.exception.ValidationException;
import com.sanchay.los.service.ProductConfigService;
import com.sanchay.los.service.ReportService;
import com.sanchay.los.service.UserService;
import com.sanchay.los.support.IntegrationTestBase;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Report SQL correctness against fixtures, product config, business date, users and lockout. */
class ReportsAndAdminIntegrationTest extends IntegrationTestBase {

    private void fixtures() {
        Customer repeat = customer("Repeat Applicant", LocalDate.of(1985, 1, 1));
        LoanApplication rejected = draft(repeat, Product.PERSONAL, "30000", 12, "50000", "0");
        submit(rejected);
        LoanApplication disbursed = creditApproved(repeat);
        disburse(disbursed);
        Customer noDisb = customer("Never Disbursed", LocalDate.of(1990, 2, 2));
        submit(eligibleDraft(noDisb));
        Customer edu = customer("Edu Only", LocalDate.of(1995, 3, 3));
        draft(edu, Product.EDUCATION, "200000", 24, "50000", "0");
    }

    private ReportService.ReportOutput run(String code, Map<String, String> p) {
        return core.reportService().run(code, p, null, null, 0, 50);
    }

    @Test
    @DisplayName("R1 register with filters, pagination and totals")
    void r1() {
        fixtures();
        var all = run("R1_APPLICATION_REGISTER", Map.of());
        assertThat(all.totalRows()).isEqualTo(4);
        assertThat(all.totals().get("requested_amount")).isEqualByComparingTo("430000.00");
        assertThat(all.columns()).extracting("name").doesNotContain("total_rows");
        var personal = run("R1_APPLICATION_REGISTER", Map.of("product", "PERSONAL", "status", "REJECTED"));
        assertThat(personal.totalRows()).isEqualTo(1);
        var page = core.reportService().run("R1_APPLICATION_REGISTER", Map.of(), "requestedAmount", true, 1, 2);
        assertThat(page.rows()).hasSize(2);
        assertThat(page.totalRows()).isEqualTo(4);
        assertThat(page.sql()).contains("ORDER BY la.requested_amount DESC");
        assertThatThrownBy(() -> run("R1_APPLICATION_REGISTER", Map.of("product", "CAR"))).isInstanceOf(ValidationException.class);
        assertThatThrownBy(() -> run("R1_APPLICATION_REGISTER", Map.of("from", "2026-11-30", "to", "2026-11-01")))
                .isInstanceOf(ValidationException.class);
    }

    @Test
    @DisplayName("R2-R6 aggregates: pipeline, disbursement summary, overdue, NOT EXISTS, HAVING")
    void aggregates() {
        fixtures();
        var r2a = run("R2A_PRODUCT_PIPELINE", Map.of());
        assertThat(r2a.totals().get("application_count")).isEqualByComparingTo("4");
        var r2b = run("R2B_BRANCH_PIPELINE", Map.of());
        assertThat(r2b.rows()).allSatisfy(r -> assertThat(r.get("branch_code")).isEqualTo("BR001"));
        var r3 = run("R3A_DISBURSEMENT_SUMMARY", Map.of("granularity", "DAILY", "from", "2026-11-01", "to", "2026-11-30"));
        assertThat(r3.rows()).singleElement().satisfies(r -> {
            assertThat(r.get("period")).isEqualTo("2026-11-26");
            assertThat((BigDecimal) r.get("total_amount")).isEqualByComparingTo("100000.00");
        });
        var q = run("R3A_DISBURSEMENT_SUMMARY", Map.of("granularity", "QUARTERLY", "from", "2026-11-01", "to", "2026-11-30"));
        assertThat(q.rows().get(0).get("period")).isEqualTo("FY2026-27 Q3");
        var r3b = run("R3B_BRANCH_DISBURSEMENT", Map.of("from", "2026-11-26", "to", "2026-11-26"));
        assertThat(r3b.rows()).hasSize(1);
        exec("UPDATE loan_application SET submitted_at = '2026-11-20 10:00:00' WHERE status = 'UNDER_REVIEW'");
        var r4 = run("R4_OVERDUE_REVIEWS", Map.of());
        assertThat(r4.rows()).singleElement().satisfies(r -> assertThat(r.get("days_waiting")).isEqualTo(6L));
        var r5 = run("R5_CUSTOMERS_WITHOUT_DISBURSEMENT", Map.of());
        assertThat(r5.rows()).extracting(r -> r.get("customer_name")).containsExactlyInAnyOrder("Never Disbursed", "Edu Only");
        assertThat(r5.rows()).allSatisfy(r -> assertThat((String) r.get("mobile_masked")).contains("XXXXXX"));
        var r6 = run("R6_REPEAT_APPLICANTS", Map.of());
        assertThat(r6.rows()).singleElement().satisfies(r -> {
            assertThat(r.get("customer_name")).isEqualTo("Repeat Applicant");
            assertThat(r.get("application_count")).isEqualTo(2L);
        });
    }

    @Test
    @DisplayName("Exports: CSV with BOM and Indian amounts, XLSX readable, export audited")
    void exports() throws Exception {
        fixtures();
        var csv = core.reportService().export("R1_APPLICATION_REGISTER", new HashMap<>(), null, null, "csv", admin);
        String text = new String(csv.bytes(), StandardCharsets.UTF_8);
        assertThat(text).startsWith("﻿Application Number,").contains("\"1,00,000.00\"").contains("TOTAL");
        var xlsx = core.reportService().export("R6_REPEAT_APPLICANTS", new HashMap<>(), null, null, "xlsx", admin);
        try (var wb = new XSSFWorkbook(new ByteArrayInputStream(xlsx.bytes()))) {
            assertThat(wb.getSheetAt(0).getRow(0).getCell(0).getStringCellValue()).isEqualTo("Customer Code");
        }
        assertThat(count("SELECT COUNT(*) FROM audit_log WHERE event_type = 'REPORT_EXPORT'")).isEqualTo(2);
    }

    @Test
    @DisplayName("Product config: validation (min <= max), versioning and audit")
    void productConfig() {
        var r = core.productConfigService().current(Product.EDUCATION);
        assertThatThrownBy(() -> core.productConfigService().update(Product.EDUCATION, new ProductConfigService.RulesInput(
                new BigDecimal("500000"), new BigDecimal("100000"), 12, 84, r.minMonthlyIncome(), r.annualInterestRate(),
                r.maxFoirPercent(), false, 21, 60, "Swap the limits by mistake"), admin))
                .isInstanceOf(ValidationException.class)
                .satisfies(e -> assertThat(((ValidationException) e).fieldErrors()).containsKey("maxAmount"));
        assertThatThrownBy(() -> core.productConfigService().update(Product.EDUCATION, new ProductConfigService.RulesInput(
                r.minAmount(), r.maxAmount(), 12, 84, r.minMonthlyIncome(), r.annualInterestRate(), r.maxFoirPercent(),
                false, 21, 60, "short"), admin)).isInstanceOf(ValidationException.class);
        assertThatThrownBy(() -> core.productConfigService().update(Product.EDUCATION, new ProductConfigService.RulesInput(
                r.minAmount(), r.maxAmount(), 12, 84, r.minMonthlyIncome(), r.annualInterestRate(), r.maxFoirPercent(),
                false, 21, 60, "Valid reason here"), lo)).isInstanceOf(com.sanchay.los.model.exception.AuthorizationException.class);
        var v2 = core.productConfigService().update(Product.EDUCATION, new ProductConfigService.RulesInput(
                r.minAmount(), new BigDecimal("1500000"), 12, 96, r.minMonthlyIncome(), r.annualInterestRate(),
                r.maxFoirPercent(), false, 21, 60, "Raise education ceiling for FY27"), admin);
        assertThat(v2.versionNo()).isEqualTo(2);
        assertThat(core.productConfigService().history(Product.EDUCATION)).hasSize(2);
        assertThat(ProductConfigService.diff(r, v2)).containsKeys("maxAmount", "maxTenureMonths").hasSize(2);
    }

    @Test
    @DisplayName("Users: BCrypt login, lockout after 5 failures, password policy, forced change")
    void usersAndLockout() {
        UserService users = core.userService();
        assertThat(users.bootstrapAdmin("Bootstrap#Pass2026")).isTrue();
        assertThat(users.bootstrapAdmin("Bootstrap#Pass2026")).isFalse();
        AppUser adminUser = users.authenticate("admin", "Bootstrap#Pass2026", "1.2.3.4", "junit");
        assertThat(adminUser.mustChangePassword()).isTrue();
        var adminCtx = ctx("ADMIN", Role.ADMIN);
        users.create(new UserService.UserInput("rv.new", "New Reviewer", "BR001", EnumSet.of(Role.REVIEWER), true),
                "Temp#Pass12345", adminCtx);
        assertThatThrownBy(() -> users.create(new UserService.UserInput("RV.NEW", "Dup", null, EnumSet.of(Role.REVIEWER), true),
                "Temp#Pass12345", adminCtx)).isInstanceOf(DuplicateResourceException.class);
        assertThatThrownBy(() -> UserService.validatePolicy("X", "short")).isInstanceOf(ValidationException.class);
        assertThatThrownBy(() -> UserService.validatePolicy("X", "alllowercase123!")).isInstanceOf(ValidationException.class);
        for (int i = 1; i <= 5; i++) {
            // every failure looks the same to the caller: no attempt counts, no "locked" hint
            assertThatThrownBy(() -> users.authenticate("RV.NEW", "wrong-password", "1.2.3.4", "junit"))
                    .isInstanceOf(AuthenticationException.class).hasMessage(UserService.SIGN_IN_FAILED)
                    .extracting("code").isEqualTo("BAD_CREDENTIALS");
        }
        assertThat(users.find("RV.NEW").lockedUntil()).isNotNull();
        // the right password does not get in while locked, and the answer is the same as for a wrong one
        assertThatThrownBy(() -> users.authenticate("RV.NEW", "Temp#Pass12345", "1.2.3.4", "junit"))
                .isInstanceOf(AuthenticationException.class).hasMessage(UserService.SIGN_IN_FAILED);
        assertThatThrownBy(() -> users.authenticate("NO.SUCH.USER", "Temp#Pass12345", "1.2.3.4", "junit"))
                .isInstanceOf(AuthenticationException.class).hasMessage(UserService.SIGN_IN_FAILED);
        users.resetPassword("RV.NEW", "Fresh#Pass12345", adminCtx);
        AppUser ok = users.authenticate("RV.NEW", "Fresh#Pass12345", "1.2.3.4", "junit");
        assertThat(ok.mustChangePassword()).isTrue();
        users.changePassword("RV.NEW", "Fresh#Pass12345", "MyOwn#Secret2026", ctx("RV.NEW", Role.REVIEWER));
        assertThat(users.find("RV.NEW").mustChangePassword()).isFalse();
        assertThat(count("SELECT COUNT(*) FROM audit_log WHERE event_type = 'ACCOUNT_LOCKED'")).isEqualTo(1);
        assertThat(count("SELECT COUNT(*) FROM audit_log WHERE event_type = 'LOGIN_FAILURE'")).isGreaterThanOrEqualTo(6);
    }

    @Test
    @DisplayName("Customer search by code, partial name (case-insensitive) and mobile; KYC is encrypted and masked")
    void customerSearchAndKyc() {
        Customer c = customer("Ishaan Banerjee", LocalDate.of(1992, 9, 9));
        assertThat(core.customerService().search("ishaan", 0, 10).items()).hasSize(1);
        assertThat(core.customerService().search(c.getCustomerCode().toLowerCase(), 0, 10).items()).hasSize(1);
        assertThat(core.customerService().search(c.getMobile().substring(0, 6), 0, 10).items()).hasSize(1);
        String stored = core.tx().read(conn -> com.sanchay.los.dao.Jdbc.queryOne(conn,
                "SELECT HEX(aadhaar_enc) FROM customer WHERE customer_id = ?", rs -> rs.getString(1), c.getCustomerId())).orElseThrow();
        assertThat(stored).hasSize(80); // 12-byte IV + 12-byte ciphertext + 16-byte GCM tag
        var reveal = core.customerService().revealKyc(c.getCustomerId(), auditor);
        assertThat(reveal.aadhaar().replace(" ", "")).endsWith(c.getAadhaarLast4());
        assertThatThrownBy(() -> core.customerService().revealKyc(c.getCustomerId(), lo))
                .isInstanceOf(com.sanchay.los.model.exception.AuthorizationException.class);
        assertThat(count("SELECT COUNT(*) FROM audit_log WHERE event_type = 'KYC_REVEAL'")).isEqualTo(1);
        var in = customerInput("Bad Pan", LocalDate.of(1990, 1, 1), uniqueMobile());
        assertThatThrownBy(() -> core.customerService().create(new com.sanchay.los.model.input.CustomerInput(in.fullName(),
                in.dateOfBirth(), in.mobile(), in.email(), in.addressLine1(), null, in.city(), in.state(), in.pinCode(),
                "ABC12345FG", in.aadhaar()), lo)).isInstanceOf(ValidationException.class)
                .satisfies(e -> assertThat(((ValidationException) e).fieldErrors()).containsOnlyKeys("pan"));
        assertThat(core.applicationService().search(new com.sanchay.los.dao.LoanApplicationDao.Filter(null,
                java.util.List.of(ApplicationStatus.DRAFT), null, null, null, null, null, null, null, true), 0, 10).total()).isZero();
    }
}
