package com.sanchay.los.web;

import com.sanchay.los.config.CoreContext;
import com.sanchay.los.model.AppUser;
import com.sanchay.los.model.Customer;
import com.sanchay.los.model.LoanApplication;
import com.sanchay.los.model.Product;
import com.sanchay.los.model.RequestContext;
import com.sanchay.los.model.Role;
import com.sanchay.los.model.input.ApplicationInput;
import com.sanchay.los.model.exception.NotFoundException;
import com.sanchay.los.model.input.CustomerInput;
import com.sanchay.los.service.UserService;
import com.sanchay.los.utility.Verhoeff;
import com.sanchay.los.web.security.LosPrincipal;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** MockMvc: authentication, CSRF, the role access matrix, maker-checker, problem+json and security headers. */
@SpringBootTest
@AutoConfigureMockMvc
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class WebSecurityTest {
    /** Local test database used when LOS_TEST_DB_URL is not set; never point tests at the application database. */
    static final String DEFAULT_URL =
            "jdbc:mysql://127.0.0.1:3306/los_web?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=Asia/Kolkata";
    private static final AtomicInteger SEQ = new AtomicInteger((int) (System.nanoTime() % 100_000));

    @Autowired
    MockMvc mvc;
    @Autowired
    CoreContext core;

    @DynamicPropertySource
    static void db(DynamicPropertyRegistry r) {
        String url = System.getenv("LOS_TEST_DB_URL");
        r.add("los.db.url", () -> url == null || url.isBlank() ? DEFAULT_URL : url);
        r.add("los.db.user", () -> System.getenv().getOrDefault("LOS_TEST_DB_USER", "los"));
        r.add("los.db.password", () -> System.getenv().getOrDefault("LOS_TEST_DB_PASSWORD", ""));
        r.add("los.utilities.start-scheduler", () -> "false");
        r.add("los.storage.documents-dir", () -> System.getProperty("java.io.tmpdir") + "/los-web-docs");
        r.add("los.storage.exports-dir", () -> System.getProperty("java.io.tmpdir") + "/los-web-exports");
    }

    /**
     * Signs in as a real user: every request is re-checked against app_user (SessionValidationFilter), so the
     * user is created (or its roles aligned) in the database first.
     */
    RequestPostProcessor as(String user, Role... roles) {
        return authenticated(principalFor(user, roles));
    }

    static RequestPostProcessor authenticated(LosPrincipal p) {
        return authentication(UsernamePasswordAuthenticationToken.authenticated(p, null,
                p.roles().stream().map(r -> new SimpleGrantedAuthority("ROLE_" + r.name())).toList()));
    }

    LosPrincipal principalFor(String code, Role... roles) {
        UserService users = core.userService();
        RequestContext harness = new RequestContext("TEST.HARNESS", Set.of(Role.ADMIN), "t", "t");
        Set<Role> want = EnumSet.copyOf(Arrays.asList(roles));
        AppUser u;
        try {
            u = users.find(code);
        } catch (NotFoundException e) {
            u = users.create(new UserService.UserInput(code, code, "BR001", want, true), "Harness#Pass2026", harness);
        }
        if (!u.roles().equals(want) || !u.active()) {
            u = users.update(code, new UserService.UserInput(code, code, "BR001", want, true), u.version(), harness);
        }
        return new LosPrincipal(u.userCode(), u.fullName(), u.branchCode(), u.roles(), false, u.version(), Instant.now());
    }

    LoanApplication underReview;

    @BeforeAll
    void fixtures() {
        int n = SEQ.incrementAndGet();
        String base = "5" + String.format("%010d", (long) n * 7919 % 10_000_000_000L);
        Customer c = core.customerService().create(new CustomerInput("Web Test Customer", LocalDate.of(1990, 1, 1),
                "7" + String.format("%09d", (long) n * 104729 % 1_000_000_000L), null, "1 Test Road", null, "Pune", "Maharashtra",
                "411001", "WEB" + (char) ('A' + n % 26) + (char) ('A' + n / 26 % 26) + String.format("%04d", n % 10000) + "T",
                base + Verhoeff.checkDigit(base)), new RequestContext("LO.WEB", Set.of(Role.LOAN_OFFICER), "t", "t"));
        LoanApplication a = core.applicationService().createDraft(new ApplicationInput(c.getCustomerId(), Product.PERSONAL, "BR001",
                new BigDecimal("100000"), 12, new BigDecimal("30000"), new BigDecimal("5000"), null, null),
                new RequestContext("LO.WEB", Set.of(Role.LOAN_OFFICER), "t", "t"));
        underReview = core.applicationService().submit(a.getApplicationId(), new RequestContext("LO.WEB", Set.of(Role.LOAN_OFFICER), "t", "t")).application();
    }

    @Test
    void anonymousApiCallIs401ProblemJson() throws Exception {
        mvc.perform(get("/api/v1/dashboard"))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
        mvc.perform(get("/api/v1/auth/me")).andExpect(status().isNoContent());
    }

    @Test
    void postWithoutCsrfIsRejected() throws Exception {
        mvc.perform(post("/api/v1/applications/" + underReview.getApplicationId() + "/review").with(as("RV.WEB", Role.REVIEWER))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"decision\":\"REJECT\",\"reason\":\"long enough reason\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("CSRF_REJECTED"));
    }

    @Test
    void badLoginIs401() throws Exception {
        mvc.perform(post("/api/v1/auth/login").with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"userCode\":\"NOBODY.HERE\",\"password\":\"Wrong#Pass12345\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("BAD_CREDENTIALS"));
    }

    @ParameterizedTest(name = "{0} {1} as {2} -> {3}")
    @CsvSource({
            "GET,/api/v1/applications,AUDITOR,200",
            "GET,/api/v1/customers,REVIEWER,200",
            "GET,/api/v1/dashboard,DISBURSEMENT_OFFICER,200",
            "GET,/api/v1/reports/R6_REPEAT_APPLICANTS,AUDITOR,200",
            "GET,/api/v1/admin/audit-log,AUDITOR,200",
            "GET,/api/v1/admin/audit-log,LOAN_OFFICER,403",
            "GET,/api/v1/admin/users,REVIEWER,403",
            "PUT,/api/v1/admin/business-date,LOAN_OFFICER,403",
            "PUT,/api/v1/admin/business-date,AUDITOR,403",
            "POST,/api/v1/customers,REVIEWER,403",
            "POST,/api/v1/customers,AUDITOR,403",
            "POST,/api/v1/utilities/overdue/run,LOAN_OFFICER,403",
            "POST,/api/v1/utilities/core-push/run,AUDITOR,403",
            "PUT,/api/v1/admin/product-config/PERSONAL,CREDIT_OFFICER,403"
    })
    void roleMatrix(String method, String url, Role role, int expected) throws Exception {
        MockHttpServletRequestBuilder b = switch (method) {
            case "GET" -> get(url);
            case "PUT" -> put(url).contentType(MediaType.APPLICATION_JSON).content("{\"businessDate\":\"2026-11-26\"}");
            default -> post(url).contentType(MediaType.APPLICATION_JSON).content("{}");
        };
        mvc.perform(b.with(as("USER." + role.name().substring(0, 3), role)).with(csrf())).andExpect(status().is(expected));
    }

    @Test
    void reviewerRoleNeededToReview() throws Exception {
        mvc.perform(post("/api/v1/applications/" + underReview.getApplicationId() + "/review").with(as("LO.OTHER", Role.LOAN_OFFICER)).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"decision\":\"APPROVE\"}"))
                .andExpect(status().isForbidden());
    }

    @Test
    void makerCannotReviewOwnApplication() throws Exception {
        mvc.perform(post("/api/v1/applications/" + underReview.getApplicationId() + "/review")
                        .with(as("LO.WEB", Role.LOAN_OFFICER, Role.REVIEWER)).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"decision\":\"APPROVE\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("MAKER_CHECKER_VIOLATION"));
    }

    @Test
    void missingRejectionReasonIs400WithFieldError() throws Exception {
        mvc.perform(post("/api/v1/applications/" + underReview.getApplicationId() + "/review").with(as("RV.WEB", Role.REVIEWER)).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"decision\":\"REJECT\",\"reason\":\"  \"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("reason"))
                .andExpect(jsonPath("$.traceId").exists());
    }

    @Test
    void invalidTransitionIs409() throws Exception {
        mvc.perform(post("/api/v1/applications/" + underReview.getApplicationId() + "/disburse").with(as("DO.WEB", Role.DISBURSEMENT_OFFICER)).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INVALID_STATE_TRANSITION"))
                .andExpect(jsonPath("$.details.currentStatus").value("UNDER_REVIEW"));
    }

    @Test
    void fractionalTenureIs400NotTruncated() throws Exception {
        mvc.perform(post("/api/v1/applications").with(as("LO.WEB", Role.LOAN_OFFICER)).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"customerId\":1,\"product\":\"PERSONAL\",\"branchCode\":\"BR001\",\"requestedAmount\":\"100000\","
                                + "\"tenureMonths\":12.5,\"monthlyIncome\":\"30000\",\"existingMonthlyObligations\":\"0\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("tenureMonths"));
    }

    @Test
    void moneyIsSerialisedAsStrings() throws Exception {
        mvc.perform(get("/api/v1/applications/" + underReview.getApplicationId()).with(as("AU.WEB", Role.AUDITOR)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.proposedEmi").value("8884.88"))
                .andExpect(jsonPath("$.allowedActions").isEmpty());
    }

    @Test
    void securityHeaders() throws Exception {
        mvc.perform(get("/api/v1/auth/config"))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Security-Policy", org.hamcrest.Matchers.containsString("frame-ancestors 'none'")))
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(header().string("X-Frame-Options", "DENY"))
                .andExpect(header().exists("X-Trace-Id"));
    }

    @Test
    void disabledUsersSessionIsRevokedOnTheNextRequest() throws Exception {
        LosPrincipal p = principalFor("RV.REVOKE", Role.REVIEWER);
        mvc.perform(get("/api/v1/dashboard").with(authenticated(p))).andExpect(status().isOk());
        AppUser u = core.userService().find("RV.REVOKE");
        core.userService().update("RV.REVOKE", new UserService.UserInput("RV.REVOKE", u.fullName(), "BR001",
                u.roles(), false), u.version(), new RequestContext("TEST.HARNESS", Set.of(Role.ADMIN), "t", "t"));
        mvc.perform(get("/api/v1/dashboard").with(authenticated(p)))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("SESSION_REVOKED"));
    }

    @Test
    void passwordResetByAdministratorRevokesTheSession() throws Exception {
        LosPrincipal p = principalFor("CO.RESET", Role.CREDIT_OFFICER);
        mvc.perform(get("/api/v1/applications").with(authenticated(p))).andExpect(status().isOk());
        core.userService().resetPassword("CO.RESET", "Fresh#Pass2026x", new RequestContext("TEST.HARNESS", Set.of(Role.ADMIN), "t", "t"));
        mvc.perform(get("/api/v1/applications").with(authenticated(p)))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("SESSION_REVOKED"));
    }

    @Test
    void sessionsExpireAfterTheAbsoluteLimit() throws Exception {
        LosPrincipal fresh = principalFor("AU.OLD", Role.AUDITOR);
        LosPrincipal old = new LosPrincipal(fresh.userCode(), fresh.fullName(), fresh.branchCode(), fresh.roles(), false,
                fresh.accountVersion(), Instant.now().minus(Duration.ofHours(9)));
        mvc.perform(get("/api/v1/dashboard").with(authenticated(old)))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("SESSION_REVOKED"));
    }

    @Test
    void demoPasswordIsNotPublishedByDefault() throws Exception {
        mvc.perform(get("/api/v1/auth/config"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.demoPassword").doesNotExist());
    }

    @Test
    void actuatorMetricsAreAdminOnly() throws Exception {
        mvc.perform(get("/actuator/metrics")).andExpect(status().isUnauthorized());
        mvc.perform(get("/actuator/metrics").with(as("RV.METRICS", Role.REVIEWER))).andExpect(status().isForbidden());
        mvc.perform(get("/actuator/metrics").with(as("AD.METRICS", Role.ADMIN))).andExpect(status().isOk());
        mvc.perform(get("/actuator/health")).andExpect(status().isOk());
    }

    @Test
    void exportPathTraversalIsRejected() throws Exception {
        mvc.perform(get("/api/v1/utilities/exports/..%2F..%2Fpom.xml").with(as("AD.WEB", Role.ADMIN)))
                .andExpect(status().is4xxClientError());
        mvc.perform(get("/api/v1/utilities/exports/pending_reviews_20991231.csv").with(as("AD.WEB", Role.ADMIN)))
                .andExpect(status().isNotFound());
    }
}
