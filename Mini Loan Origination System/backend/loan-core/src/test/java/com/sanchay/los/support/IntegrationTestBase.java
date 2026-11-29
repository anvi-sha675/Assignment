package com.sanchay.los.support;

import com.sanchay.los.config.CoreContext;
import com.sanchay.los.config.LosProperties;
import com.sanchay.los.config.LosPropertiesLoader;
import com.sanchay.los.dao.Jdbc;
import com.sanchay.los.model.Customer;
import com.sanchay.los.model.LoanApplication;
import com.sanchay.los.model.Product;
import com.sanchay.los.model.RequestContext;
import com.sanchay.los.model.Role;
import com.sanchay.los.model.input.ApplicationInput;
import com.sanchay.los.model.input.CustomerInput;
import com.sanchay.los.service.ApplicationService;
import com.sanchay.los.service.DisbursementService;
import com.sanchay.los.utility.Verhoeff;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.TestInstance;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Real MySQL 8 for integration tests: LOS_TEST_DB_URL (+ LOS_TEST_DB_USER / LOS_TEST_DB_PASSWORD) if set,
 * otherwise a local {@value #DEFAULT_URL}. Use a dedicated, disposable database: each test class gets a
 * clean, migrated schema and each test starts from empty transactional tables. The wall clock is fixed at
 * 2026-11-26 10:00 IST.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public abstract class IntegrationTestBase {
    public static final ZoneId IST = ZoneId.of("Asia/Kolkata");
    public static final LocalDate TODAY = LocalDate.of(2026, 11, 26);

    /** Local test database used when LOS_TEST_DB_URL is not set; never point tests at the application database. */
    public static final String DEFAULT_URL =
            "jdbc:mysql://127.0.0.1:3306/los_test?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=Asia/Kolkata";

    private static final AtomicInteger SEQ = new AtomicInteger(100);

    protected CoreContext core;
    protected Path dataDir;

    protected final RequestContext lo = ctx("LO.TEST", Role.LOAN_OFFICER);
    protected final RequestContext lo2 = ctx("LO.OTHER", Role.LOAN_OFFICER);
    protected final RequestContext rv = ctx("RV.TEST", Role.REVIEWER);
    protected final RequestContext co = ctx("CO.TEST", Role.CREDIT_OFFICER);
    protected final RequestContext dO = ctx("DO.TEST", Role.DISBURSEMENT_OFFICER);
    protected final RequestContext admin = ctx("ADMIN.TEST", Role.ADMIN);
    protected final RequestContext auditor = ctx("AU.TEST", Role.AUDITOR);

    public static RequestContext ctx(String user, Role... roles) {
        return new RequestContext(user, Set.of(roles), "127.0.0.1", "junit");
    }

    protected static String[] database() {
        String url = System.getenv("LOS_TEST_DB_URL");
        return new String[]{url == null || url.isBlank() ? DEFAULT_URL : url,
                System.getenv().getOrDefault("LOS_TEST_DB_USER", "los"),
                System.getenv().getOrDefault("LOS_TEST_DB_PASSWORD", "")};
    }

    protected Clock clock() {
        return Clock.fixed(LocalDateTime.of(TODAY, java.time.LocalTime.of(10, 0)).atZone(IST).toInstant(), IST);
    }

    @BeforeAll
    void startCore() throws IOException {
        String[] db = database();
        dataDir = Files.createTempDirectory("los-it-");
        LosProperties props = LosProperties.withOverrides(LosPropertiesLoader.load(), Map.of(
                "los.profile", "test",
                "los.db.user", db[1],
                "los.db.password", db[2],
                "los.db.pool-size", "8",
                "los.storage.documents-dir", dataDir.resolve("documents").toString(),
                "los.storage.exports-dir", dataDir.resolve("exports").toString(),
                "los.utilities.enabled", "false"));
        core = new CoreContext(props, clock(), db[0], true);
    }

    @AfterAll
    void stopCore() {
        if (core != null) {
            core.close();
        }
    }

    @BeforeEach
    void resetData() throws SQLException {
        try (Connection c = core.dataSource().getConnection(); Statement s = c.createStatement()) {
            s.execute("SET FOREIGN_KEY_CHECKS = 0");
            for (String t : new String[]{"ng_core_banking", "system_alerts", "application_document", "application_history",
                    "idempotency_record", "disbursement", "loan_application", "customer", "utility_run", "audit_log",
                    "app_user_role", "app_user"}) {
                s.execute("TRUNCATE TABLE " + t);
            }
            s.execute("SET FOREIGN_KEY_CHECKS = 1");
            s.execute("DELETE FROM sequence_counter WHERE seq_name <> 'CUSTOMER'");
            s.execute("UPDATE sequence_counter SET next_value = 1");
            s.execute("DELETE FROM product_config WHERE version_no > 1");
            s.execute("UPDATE system_parameter SET param_value = NULL WHERE param_key = 'BUSINESS_DATE'");
            s.execute("UPDATE system_parameter SET param_value = '2' WHERE param_key = 'OVERDUE_THRESHOLD_DAYS'");
        }
        core.clock().invalidate();
        core.productConfigService().invalidate();
        core.faultInjector().disarm();
    }

    // fixtures

    protected static String uniqueMobile() {
        return "9" + String.format("%09d", SEQ.incrementAndGet() * 7919L % 1_000_000_000L);
    }

    protected static String uniquePan() {
        int n = SEQ.incrementAndGet();
        return "ABC" + (char) ('A' + n % 26) + (char) ('A' + (n / 26) % 26) + String.format("%04d", n % 10000) + "Z";
    }

    protected static String uniqueAadhaar() {
        String base = "3" + String.format("%010d", SEQ.incrementAndGet() * 104729L % 10_000_000_000L);
        return base + Verhoeff.checkDigit(base);
    }

    protected CustomerInput customerInput(String name, LocalDate dob, String mobile) {
        return new CustomerInput(name, dob, mobile, null, "12, MG Road", null, "Mumbai", "Maharashtra", "400001",
                uniquePan(), uniqueAadhaar());
    }

    protected Customer customer(String name, LocalDate dob) {
        return core.customerService().create(customerInput(name, dob, uniqueMobile()), lo);
    }

    protected Customer customer() {
        int n = SEQ.incrementAndGet();
        return customer("Test Customer " + (char) ('A' + n % 26) + (char) ('a' + (n / 26) % 26), LocalDate.of(1990, 6, 15));
    }

    protected ApplicationInput input(long customerId, Product product, String amount, int tenure, String income, String obligations) {
        return new ApplicationInput(customerId, product, "BR001", new BigDecimal(amount), tenure, new BigDecimal(income),
                new BigDecimal(obligations), null, null);
    }

    protected LoanApplication draft(Customer c, Product p, String amount, int tenure, String income, String obligations) {
        return core.applicationService().createDraft(input(c.getCustomerId(), p, amount, tenure, income, obligations), lo);
    }

    protected LoanApplication eligibleDraft(Customer c) {
        return draft(c, Product.PERSONAL, "100000", 12, "30000", "5000");
    }

    protected ApplicationService.SubmissionOutcome submit(LoanApplication a) {
        return core.applicationService().submit(a.getApplicationId(), lo);
    }

    /** Takes an application all the way to APPROVED + credit approved. */
    protected LoanApplication creditApproved(Customer c) {
        LoanApplication a = eligibleDraft(c);
        submit(a);
        core.reviewService().approve(a.getApplicationId(), "Documents verified", rv);
        return core.creditApprovalService().submit(a.getApplicationId(), null, co).application();
    }

    protected DisbursementService.DisbursementOutcome disburse(LoanApplication a) {
        return core.disbursementService().disburse(a.getApplicationId(), new DisbursementService.DisburseRequest(null, null), null, dO);
    }

    protected long count(String sql, Object... params) {
        return core.tx().read(c -> Jdbc.count(c, sql, params));
    }

    protected void exec(String sql, Object... params) {
        core.tx().run(t -> Jdbc.update(t.connection(), sql, params));
    }

    protected LoanApplication reload(LoanApplication a) {
        return core.applicationService().get(a.getApplicationId());
    }
}
