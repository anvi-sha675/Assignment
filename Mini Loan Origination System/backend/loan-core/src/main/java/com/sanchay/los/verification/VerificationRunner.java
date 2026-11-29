package com.sanchay.los.verification;

import com.sanchay.los.config.CoreContext;
import com.sanchay.los.config.LosProperties;
import com.sanchay.los.dao.Jdbc;
import com.sanchay.los.model.ApplicationHistory;
import com.sanchay.los.model.ApplicationStatus;
import com.sanchay.los.model.Customer;
import com.sanchay.los.model.LoanApplication;
import com.sanchay.los.model.Product;
import com.sanchay.los.model.RequestContext;
import com.sanchay.los.model.Role;
import com.sanchay.los.model.TriggerType;
import com.sanchay.los.model.UtilityRun;
import com.sanchay.los.model.exception.LosException;
import com.sanchay.los.model.input.ApplicationInput;
import com.sanchay.los.model.input.CustomerInput;
import com.sanchay.los.service.ApplicationFormService;
import com.sanchay.los.service.ApplicationService;
import com.sanchay.los.service.DisbursementService;
import com.sanchay.los.service.FaultInjector;
import com.sanchay.los.utility.IndianCurrencyFormatter;
import com.sanchay.los.utility.Verhoeff;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

/**
 * Verification Center: runs the mandatory demonstration scenarios against an ISOLATED schema
 * (los_verify, dropped and re-created on every run), so live data is never touched. Each result records
 * what was expected, what actually happened, and the application_history rows produced.
 */
public final class VerificationRunner {
    private static final Logger log = LoggerFactory.getLogger(VerificationRunner.class);
    public static final LocalDate BUSINESS_DATE = LocalDate.of(2026, 11, 26);
    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss");

    private final LosProperties props;
    private final Path workDir;

    public record ScenarioResult(String id, String title, String requirement, boolean passed, List<String> expected,
                                 List<String> actual, List<String> history, long durationMs, String error) {
    }

    public record Scenario(String id, String title, String requirement) {
    }

    /** One assertion log for a scenario. */
    static final class Check {
        final List<String> expected = new ArrayList<>();
        final List<String> actual = new ArrayList<>();
        final List<String> history = new ArrayList<>();
        boolean ok = true;

        void expect(String what, boolean condition, String observed) {
            expected.add(what);
            actual.add((condition ? "PASS  " : "FAIL  ") + observed);
            ok &= condition;
        }

        <T extends Throwable> void expectThrows(String what, Class<T> type, Runnable action) {
            try {
                action.run();
                expect(what, false, "no exception was thrown");
            } catch (Throwable e) {
                String code = e instanceof LosException le ? le.code() + ": " : "";
                expect(what, type.isInstance(e), e.getClass().getSimpleName() + " - " + code + e.getMessage());
            }
        }
    }

    private record Def(Scenario scenario, Consumer<Env> body) {
    }

    /** Context handed to each scenario. */
    static final class Env {
        final CoreContext core;
        final Check check;
        final AtomicInteger seq;
        final RequestContext lo = ctx("VERIFY.LO", Role.LOAN_OFFICER);
        final RequestContext rv = ctx("VERIFY.RV", Role.REVIEWER);
        final RequestContext co = ctx("VERIFY.CO", Role.CREDIT_OFFICER);
        final RequestContext dO = ctx("VERIFY.DO", Role.DISBURSEMENT_OFFICER);
        final RequestContext admin = ctx("VERIFY.ADMIN", Role.ADMIN);

        Env(CoreContext core, Check check, AtomicInteger seq) {
            this.core = core;
            this.check = check;
            this.seq = seq;
        }

        static RequestContext ctx(String user, Role role) {
            return new RequestContext(user, Set.of(role), "127.0.0.1", "verification-center");
        }

        Customer customer(String name, LocalDate dob) {
            int n = seq.incrementAndGet();
            String base = "4" + String.format("%010d", n * 7_919_311L % 10_000_000_000L);
            return core.customerService().create(new CustomerInput(name, dob, "8" + String.format("%09d", n * 104_729L % 1_000_000_000L),
                    null, "1, Verification Lane", null, "Mumbai", "Maharashtra", "400001",
                    "VRF" + (char) ('A' + n % 26) + (char) ('A' + n / 26 % 26) + String.format("%04d", n) + "Q",
                    base + Verhoeff.checkDigit(base)), lo);
        }

        Customer customer() {
            int n = seq.get();
            return customer("Verify Customer " + (char) ('A' + n % 26) + (char) ('a' + n / 26 % 26), LocalDate.of(1990, 6, 15));
        }

        LoanApplication draft(Customer c, Product p, String amount, int tenure, String income, String obligations) {
            return core.applicationService().createDraft(new ApplicationInput(c.getCustomerId(), p, "BR001",
                    new BigDecimal(amount), tenure, new BigDecimal(income), new BigDecimal(obligations), null, null), lo);
        }

        ApplicationService.SubmissionOutcome submit(LoanApplication a) {
            return core.applicationService().submit(a.getApplicationId(), lo);
        }

        LoanApplication creditApproved(Customer c) {
            LoanApplication a = draft(c, Product.PERSONAL, "100000", 12, "30000", "5000");
            submit(a);
            core.reviewService().approve(a.getApplicationId(), "Verified", rv);
            return core.creditApprovalService().submit(a.getApplicationId(), null, co).application();
        }

        LoanApplication reload(LoanApplication a) {
            return core.applicationService().get(a.getApplicationId());
        }

        long count(String sql, Object... params) {
            return core.tx().read(c -> Jdbc.count(c, sql, params));
        }

        void exec(String sql, Object... params) {
            core.tx().run(t -> Jdbc.update(t.connection(), sql, params));
        }

        void recordHistory(LoanApplication a) {
            DateTimeFormatter f = DateTimeFormatter.ofPattern("dd MMM HH:mm:ss");
            for (ApplicationHistory h : core.applicationService().history(a.getApplicationId())) {
                check.history.add(a.getApplicationNumber() + "  " + f.format(h.performedAt()) + "  " + h.action() + "  "
                        + (h.oldStatus() == null ? "-" : h.oldStatus()) + " -> " + h.newStatus() + "  by " + h.performedBy()
                        + (h.remarks() == null ? "" : "  | " + h.remarks()));
            }
        }
    }

    public VerificationRunner(LosProperties props, Path workDir) {
        this.props = props;
        this.workDir = workDir;
    }

    public static List<Scenario> catalogue() {
        return definitions().stream().map(Def::scenario).toList();
    }

    /** Derives the isolated schema URL from the main URL when VERIFY_DB_URL is not set. */
    public String verificationUrl() {
        String explicit = props.verificationDbUrl();
        if (explicit != null && !explicit.isBlank()) {
            return explicit;
        }
        String main = props.dbUrl();
        int q = main.indexOf('?');
        String base = q < 0 ? main : main.substring(0, q);
        String query = q < 0 ? "" : main.substring(q);
        int slash = base.lastIndexOf('/');
        return base.substring(0, slash + 1) + "los_verify" + query;
    }

    /** Runs all scenarios (or the one whose id is given) on a freshly reset isolated schema. */
    public synchronized List<ScenarioResult> run(String onlyId) {
        Path dir = workDir.resolve("verify-" + System.nanoTime());
        LosProperties isolated = LosProperties.withOverrides(props, Map.of(
                "los.profile", "test",
                "los.storage.documents-dir", dir.resolve("documents").toString(),
                "los.storage.exports-dir", dir.resolve("exports").toString(),
                "los.utilities.enabled", "false"));
        ZoneId ist = ZoneId.of("Asia/Kolkata");
        Clock clock = Clock.fixed(LocalDateTime.of(BUSINESS_DATE, LocalTime.of(10, 0)).atZone(ist).toInstant(), ist);
        String url = verificationUrl();
        List<ScenarioResult> results = new ArrayList<>();
        AtomicInteger seq = new AtomicInteger(10);
        CoreContext core = new CoreContext(isolated, clock, url, true);
        try {
            for (Def def : definitions()) {
                if (onlyId != null && !onlyId.isBlank() && !def.scenario().id().equalsIgnoreCase(onlyId)) {
                    continue;
                }
                Check check = new Check();
                long t0 = System.nanoTime();
                String error = null;
                try {
                    if (def.scenario().id().equals("S12")) {
                        core = persistenceScenario(core, isolated, clock, url, check, seq);
                    } else {
                        def.body().accept(new Env(core, check, seq));
                    }
                } catch (RuntimeException e) {
                    log.warn("Verification scenario {} raised", def.scenario().id(), e);
                    error = e.getClass().getSimpleName() + ": " + e.getMessage();
                    check.ok = false;
                } finally {
                    core.faultInjector().disarm();
                }
                results.add(new ScenarioResult(def.scenario().id(), def.scenario().title(), def.scenario().requirement(),
                        check.ok, List.copyOf(check.expected), List.copyOf(check.actual), List.copyOf(check.history),
                        Duration.ofNanos(System.nanoTime() - t0).toMillis(), error));
            }
        } finally {
            core.close();
        }
        return results;
    }

    private static CoreContext persistenceScenario(CoreContext core, LosProperties props, Clock clock, String url, Check check,
                                                   AtomicInteger seq) {
        Env env = new Env(core, check, seq);
        LoanApplication a = env.creditApproved(env.customer());
        core.disbursementService().disburse(a.getApplicationId(), null, null, env.dO);
        core.corePushUtility().runCycle(TriggerType.MANUAL, "VERIFY.ADMIN");
        long apps = env.count("SELECT COUNT(*) FROM loan_application");
        long history = env.count("SELECT COUNT(*) FROM application_history");
        long core1 = env.count("SELECT COUNT(*) FROM ng_core_banking");
        long runs = env.count("SELECT COUNT(*) FROM utility_run");
        core.close();
        CoreContext restarted = new CoreContext(props, clock, url, false);
        Env env2 = new Env(restarted, check, seq);
        check.expect("Applications survive a restart (" + apps + ")", env2.count("SELECT COUNT(*) FROM loan_application") == apps,
                env2.count("SELECT COUNT(*) FROM loan_application") + " applications after restart");
        check.expect("History survives (" + history + " rows)", env2.count("SELECT COUNT(*) FROM application_history") == history,
                env2.count("SELECT COUNT(*) FROM application_history") + " history rows after restart");
        check.expect("Core banking rows and utility runs survive", env2.count("SELECT COUNT(*) FROM ng_core_banking") == core1
                        && env2.count("SELECT COUNT(*) FROM utility_run") == runs,
                env2.count("SELECT COUNT(*) FROM ng_core_banking") + " core rows, " + env2.count("SELECT COUNT(*) FROM utility_run") + " runs");
        check.expect("Status after restart is EXIT", env2.reload(a).getStatus() == ApplicationStatus.EXIT, env2.reload(a).getStatus().name());
        env2.recordHistory(a);
        return restarted;
    }

    // scenarios

    private static List<Def> definitions() {
        List<Def> d = new ArrayList<>();
        d.add(new Def(new Scenario("S01", "Product min/max boundaries", "Assignment: Rules; scenario 1"), e -> {
            String[][] personal = {{"49999.99", "12", "false"}, {"50000", "12", "true"}, {"500000", "60", "true"},
                    {"500000.01", "60", "false"}, {"100000", "11", "false"}, {"100000", "61", "false"}};
            for (String[] p : personal) {
                var out = e.submit(e.draft(e.customer(), Product.PERSONAL, p[0], Integer.parseInt(p[1]), "200000", "0"));
                boolean want = Boolean.parseBoolean(p[2]);
                e.check.expect("PERSONAL " + IndianCurrencyFormatter.rupees(new BigDecimal(p[0])) + " / " + p[1] + " months -> "
                        + (want ? "eligible" : "rejected"), out.result().eligible() == want,
                        out.application().getStatus() + (out.result().violations().isEmpty() ? "" : " " + out.result().violations().get(0).message()));
            }
            String[][] edu = {{"99999.99", "84", "false"}, {"100000", "84", "true"}, {"1000000", "84", "true"},
                    {"1000000.01", "84", "false"}, {"200000", "11", "false"}, {"200000", "85", "false"}};
            for (String[] p : edu) {
                var out = e.submit(e.draft(e.customer(), Product.EDUCATION, p[0], Integer.parseInt(p[1]), "200000", "0"));
                boolean want = Boolean.parseBoolean(p[2]);
                e.check.expect("EDUCATION " + IndianCurrencyFormatter.rupees(new BigDecimal(p[0])) + " / " + p[1] + " months -> "
                        + (want ? "eligible" : "rejected"), out.result().eligible() == want,
                        out.application().getStatus() + (out.result().violations().isEmpty() ? "" : " " + out.result().violations().get(0).message()));
            }
            String[][] income = {{"EDUCATION", "14999.99", "false"}, {"EDUCATION", "15000", "true"},
                    {"PERSONAL", "19999.99", "false"}, {"PERSONAL", "20000", "true"}};
            for (String[] p : income) {
                Product prod = Product.valueOf(p[0]);
                var out = e.submit(e.draft(e.customer(), prod, prod == Product.PERSONAL ? "60000" : "100000", 60, p[1], "0"));
                boolean want = Boolean.parseBoolean(p[2]);
                e.check.expect(p[0] + " income " + IndianCurrencyFormatter.rupees(new BigDecimal(p[1])) + " -> " + (want ? "pass" : "MIN_INCOME fail"),
                        out.result().eligible() == want, out.application().getStatus().name());
            }
        }));
        d.add(new Def(new Scenario("S02", "Ages 20 / 21 / 60 / 61 on the business date", "Assignment: Common rules; scenario 2"), e -> {
            Object[][] cases = {{LocalDate.of(2005, 11, 27), false, "20 (turns 21 tomorrow)"}, {LocalDate.of(2005, 11, 26), true, "21 today"},
                    {LocalDate.of(1966, 11, 27), true, "60 (turns 61 tomorrow)"}, {LocalDate.of(1965, 11, 26), false, "61 today"}};
            for (Object[] c : cases) {
                LoanApplication a = e.draft(e.customer("Age Case", (LocalDate) c[0]), Product.PERSONAL, "100000", 12, "30000", "5000");
                var out = e.submit(a);
                e.check.expect("DOB " + c[0] + ", age " + c[2] + " -> " + ((boolean) c[1] ? "eligible" : "AGE_RANGE fail"),
                        out.result().eligible() == (boolean) c[1], out.application().getStatus() + " "
                                + out.result().checks().stream().filter(x -> x.ruleCode().equals("AGE_RANGE")).findFirst().map(x -> x.actual()).orElse(""));
            }
            e.check.expectThrows("Future date of birth is rejected at capture", com.sanchay.los.model.exception.ValidationException.class,
                    () -> e.customer("Future Born", BUSINESS_DATE.plusDays(1)));
        }));
        d.add(new Def(new Scenario("S03", "Duplicate mobile and one active application per product", "Assignment: Common rules; scenario 3"), e -> {
            Customer c = e.customer("Aarav Sharma", LocalDate.of(1990, 5, 14));
            LoanApplication a = e.draft(c, Product.PERSONAL, "100000", 12, "30000", "5000");
            e.submit(a);
            e.check.expectThrows("Same mobile for a new customer -> 409 naming customer and active application",
                    com.sanchay.los.model.exception.DuplicateResourceException.class,
                    () -> e.core.customerService().create(new CustomerInput("Other Person", LocalDate.of(1991, 1, 1), c.getMobile(),
                            null, "x lane", null, "Pune", "Maharashtra", "411001", "ZZZPZ9999Z", "234567890124".substring(0, 11)
                            + Verhoeff.checkDigit("23456789012")), e.lo));
            e.check.expectThrows("Second active PERSONAL application -> 409", com.sanchay.los.model.exception.DuplicateResourceException.class,
                    () -> e.draft(c, Product.PERSONAL, "100000", 12, "30000", "0"));
            try {
                e.exec("INSERT INTO loan_application (application_number, customer_id, product, branch_code, branch_name, requested_amount,"
                        + " tenure_months, monthly_income, status, created_at, created_by) VALUES ('PL/BR001/2026/999999', ?, 'PERSONAL',"
                        + " 'BR001', 'x', 100000, 12, 30000, 'DRAFT', NOW(), 'X')", c.getCustomerId());
                e.check.expect("DB UNIQUE(active_key) blocks a direct insert", false, "insert succeeded");
            } catch (RuntimeException ex) {
                e.check.expect("DB UNIQUE(active_key) blocks a direct insert", ex.getMessage().contains("uk_application_active"), ex.getMessage());
            }
            Customer r = e.customer();
            LoanApplication rejected = e.draft(r, Product.PERSONAL, "40000", 12, "30000", "0");
            e.submit(rejected);
            LoanApplication afterReject = e.draft(r, Product.PERSONAL, "100000", 12, "30000", "5000");
            e.check.expect("New application allowed after REJECTED", afterReject.getStatus() == ApplicationStatus.DRAFT, afterReject.getApplicationNumber());
            Customer d2 = e.customer();
            LoanApplication disb = e.creditApproved(d2);
            e.core.disbursementService().disburse(disb.getApplicationId(), null, null, e.dO);
            LoanApplication afterDisb = e.draft(d2, Product.PERSONAL, "100000", 12, "30000", "5000");
            e.check.expect("New application allowed after DISBURSED", afterDisb.getStatus() == ApplicationStatus.DRAFT, afterDisb.getApplicationNumber());
        }));
        d.add(new Def(new Scenario("S04", "Worked EMI example", "Assignment: EMI; scenario 4"), e -> {
            var out = e.submit(e.draft(e.customer(), Product.PERSONAL, "100000", 12, "30000", "5000"));
            e.check.expect("PERSONAL 1,00,000 at 12% for 12 months -> EMI 8,884.88",
                    out.application().getProposedEmi().compareTo(new BigDecimal("8884.88")) == 0,
                    "EMI " + IndianCurrencyFormatter.rupees(out.application().getProposedEmi()));
            e.check.expect("Income 30,000, obligations 5,000 -> FOIR 46.28% PASS", out.result().eligible()
                    && IndianCurrencyFormatter.percent(out.application().getFoirPercentage()).equals("46.28%"),
                    IndianCurrencyFormatter.percent(out.application().getFoirPercentage()) + " " + out.application().getStatus());
            var bad = e.submit(e.draft(e.customer(), Product.PERSONAL, "100000", 12, "30000", "7000"));
            e.check.expect("Obligations 7,000 -> FOIR 52.95% FAIL", !bad.result().eligible(),
                    IndianCurrencyFormatter.percent(bad.application().getFoirPercentage()) + " " + bad.application().getStatus());
            e.recordHistory(out.application());
        }));
        d.add(new Def(new Scenario("S05", "FOIR exactly 50% and just above", "Assignment: FOIR; scenario 5"), e -> {
            String[][] cases = {{"6115.12", "true", "50.00%"}, {"6115.13", "false", "50.0000333%"}, {"6118.12", "false", "50.01%"}};
            for (String[] c : cases) {
                var out = e.submit(e.draft(e.customer(), Product.PERSONAL, "100000", 12, "30000", c[0]));
                String shown = out.result().checks().stream().filter(x -> x.ruleCode().equals("FOIR_LIMIT")).findFirst().orElseThrow().actual();
                e.check.expect("Obligations " + c[0] + " -> FOIR " + c[2] + " " + (Boolean.parseBoolean(c[1]) ? "PASS" : "FAIL"),
                        out.result().eligible() == Boolean.parseBoolean(c[1]) && shown.equals(c[2]),
                        shown + " (full precision " + out.result().foirPercent().toPlainString() + ") -> " + out.application().getStatus());
            }
        }));
        d.add(new Def(new Scenario("S06", "Invalid state transitions", "Assignment: Workflow; scenario 6"), e -> {
            Customer c = e.customer();
            LoanApplication a = e.draft(c, Product.PERSONAL, "100000", 12, "30000", "5000");
            e.check.expectThrows("DRAFT -> APPROVED (review a draft)", com.sanchay.los.model.exception.InvalidStateTransitionException.class,
                    () -> e.core.reviewService().approve(a.getApplicationId(), null, e.rv));
            e.submit(a);
            e.check.expectThrows("UNDER_REVIEW -> DISBURSED", com.sanchay.los.model.exception.InvalidStateTransitionException.class,
                    () -> e.core.disbursementService().disburse(a.getApplicationId(), null, null, e.dO));
            e.check.expectThrows("Edit after submit", com.sanchay.los.model.exception.InvalidStateTransitionException.class,
                    () -> e.core.applicationService().updateDraft(a.getApplicationId(), new ApplicationInput(c.getCustomerId(),
                            Product.PERSONAL, "BR001", new BigDecimal("120000"), 12, new BigDecimal("30000"), BigDecimal.ZERO, null, null), 1, e.lo));
            e.core.reviewService().reject(a.getApplicationId(), "Rejected for the verification run", e.rv);
            e.check.expectThrows("REJECTED -> APPROVED (terminal)", com.sanchay.los.model.exception.InvalidStateTransitionException.class,
                    () -> e.core.reviewService().approve(a.getApplicationId(), null, e.rv));
            e.check.expectThrows("Human DISBURSED -> EXIT", com.sanchay.los.model.exception.InvalidStateTransitionException.class,
                    () -> ApplicationStatus.DISBURSED.assertTransition(ApplicationStatus.EXIT, "VERIFY.DO"));
            e.check.expectThrows("Human DISBURSED -> CORE_BANKING_PUSH", com.sanchay.los.model.exception.InvalidStateTransitionException.class,
                    () -> ApplicationStatus.DISBURSED.assertTransition(ApplicationStatus.CORE_BANKING_PUSH, "VERIFY.ADMIN"));
            e.check.expect("Status remains REJECTED", e.reload(a).getStatus() == ApplicationStatus.REJECTED, e.reload(a).getStatus().name());
            e.recordHistory(a);
        }));
        d.add(new Def(new Scenario("S07", "Application Form generated on credit approval", "Session: Credit Approval; scenario 7"), e -> {
            LoanApplication a = e.draft(e.customer("Form Applicant", LocalDate.of(1988, 3, 3)), Product.PERSONAL, "150000", 24, "60000", "4000");
            e.submit(a);
            e.core.reviewService().approve(a.getApplicationId(), "Salary slips verified", e.rv);
            var out = e.core.creditApprovalService().submit(a.getApplicationId(), "Approved", e.co);
            Path pdf = Path.of(out.document().storagePath());
            boolean exists = Files.exists(pdf);
            String head = "";
            try {
                head = exists ? new String(Files.readAllBytes(pdf), 0, 5, StandardCharsets.US_ASCII) : "";
            } catch (IOException ex) {
                throw new UncheckedIOException(ex);
            }
            e.check.expect("PDF file exists and is a PDF", exists && head.equals("%PDF-"), pdf.getFileName() + " (" + out.document().sizeBytes() + " bytes)");
            e.check.expect("Linked in application_document", e.count("SELECT COUNT(*) FROM application_document WHERE application_id = ?", a.getApplicationId()) == 1,
                    "document id " + out.document().documentId());
            e.check.expect("credit_approved_by / at recorded", "VERIFY.CO".equals(e.reload(a).getCreditApprovedBy()) && e.reload(a).getCreditApprovedAt() != null,
                    e.reload(a).getCreditApprovedBy() + " at " + ApplicationFormService.DATE_TIME.format(e.reload(a).getCreditApprovedAt()));
            e.recordHistory(a);
        }));
        d.add(new Def(new Scenario("S08", "Duplicate reference, repeated and non-APPROVED disbursement", "Assignment: Disbursement; scenario 8"), e -> {
            LoanApplication a = e.creditApproved(e.customer());
            e.core.disbursementService().disburse(a.getApplicationId(), new DisbursementService.DisburseRequest(null, "DSB-VERIFY-DUP-0001"), null, e.dO);
            LoanApplication b = e.creditApproved(e.customer());
            e.check.expectThrows("Duplicate reference rejected", com.sanchay.los.model.exception.DuplicateResourceException.class,
                    () -> e.core.disbursementService().disburse(b.getApplicationId(), new DisbursementService.DisburseRequest(null, "DSB-VERIFY-DUP-0001"), null, e.dO));
            e.check.expectThrows("Repeated disbursement rejected", com.sanchay.los.model.exception.DuplicateResourceException.class,
                    () -> e.core.disbursementService().disburse(a.getApplicationId(), null, null, e.dO));
            LoanApplication ur = e.draft(e.customer(), Product.PERSONAL, "100000", 12, "30000", "5000");
            e.submit(ur);
            e.check.expectThrows("Disbursement from UNDER_REVIEW rejected", com.sanchay.los.model.exception.InvalidStateTransitionException.class,
                    () -> e.core.disbursementService().disburse(ur.getApplicationId(), null, null, e.dO));
            e.check.expect("Exactly one disbursement row for the application",
                    e.count("SELECT COUNT(*) FROM disbursement WHERE application_id = ?", a.getApplicationId()) == 1,
                    e.count("SELECT COUNT(*) FROM disbursement WHERE application_id = ?", a.getApplicationId()) + " row(s)");
            e.recordHistory(a);
        }));
        d.add(new Def(new Scenario("S09", "Controlled transaction failure with full rollback", "Assignment: Transactions; scenario 9"), e -> {
            LoanApplication a = e.creditApproved(e.customer());
            long hist = e.count("SELECT COUNT(*) FROM application_history WHERE application_id = ?", a.getApplicationId());
            e.core.faultInjector().arm(FaultInjector.Point.DISBURSEMENT);
            e.check.expectThrows("Injected failure after the disbursement insert", com.sanchay.los.model.exception.FaultInjectedException.class,
                    () -> e.core.disbursementService().disburse(a.getApplicationId(), null, null, e.dO));
            e.check.expect("Status unchanged (APPROVED)", e.reload(a).getStatus() == ApplicationStatus.APPROVED, e.reload(a).getStatus().name());
            e.check.expect("No disbursement row", e.count("SELECT COUNT(*) FROM disbursement WHERE application_id = ?", a.getApplicationId()) == 0,
                    e.count("SELECT COUNT(*) FROM disbursement WHERE application_id = ?", a.getApplicationId()) + " rows");
            e.check.expect("No new history row", e.count("SELECT COUNT(*) FROM application_history WHERE application_id = ?", a.getApplicationId()) == hist,
                    e.count("SELECT COUNT(*) FROM application_history WHERE application_id = ?", a.getApplicationId()) + " rows (was " + hist + ")");
            var retry = e.core.disbursementService().disburse(a.getApplicationId(), null, null, e.dO);
            e.check.expect("Retry succeeds", retry.application().getStatus() == ApplicationStatus.DISBURSED, retry.disbursement().reference());
            e.recordHistory(a);
        }));
        d.add(new Def(new Scenario("S10", "Reviews waiting exactly 2 and 3 days", "Assignment: Overdue utility; scenario 10"), e -> {
            LoanApplication two = e.draft(e.customer(), Product.PERSONAL, "100000", 12, "30000", "5000");
            e.submit(two);
            LoanApplication three = e.draft(e.customer(), Product.PERSONAL, "100000", 12, "30000", "5000");
            e.submit(three);
            e.exec("UPDATE loan_application SET submitted_at = ? WHERE application_id = ?", LocalDateTime.of(BUSINESS_DATE.minusDays(2), LocalTime.of(17, 0)), two.getApplicationId());
            e.exec("UPDATE loan_application SET submitted_at = ? WHERE application_id = ?", LocalDateTime.of(BUSINESS_DATE.minusDays(3), LocalTime.of(17, 0)), three.getApplicationId());
            UtilityRun run = e.core.overdueUtility().run(TriggerType.MANUAL, "VERIFY.ADMIN");
            e.check.expect("2 days -> no alert", e.count("SELECT COUNT(*) FROM system_alerts WHERE application_id = ?", two.getApplicationId()) == 0, "alerts for 2-day app: "
                    + e.count("SELECT COUNT(*) FROM system_alerts WHERE application_id = ?", two.getApplicationId()));
            e.check.expect("3 days -> REVIEW_OVERDUE alert", e.count("SELECT COUNT(*) FROM system_alerts WHERE application_id = ?", three.getApplicationId()) == 1, "alerts for 3-day app: "
                    + e.count("SELECT COUNT(*) FROM system_alerts WHERE application_id = ?", three.getApplicationId()));
            String csv;
            try {
                csv = Files.readString(Path.of(run.filePath()), StandardCharsets.UTF_8);
            } catch (IOException ex) {
                throw new UncheckedIOException(ex);
            }
            e.check.expect("CSV OverdueFlag: 3 days = Yes, 2 days = No", csv.contains(three.getApplicationNumber()) && csv.lines()
                            .anyMatch(l -> l.startsWith(three.getApplicationNumber()) && l.endsWith(",3,Yes"))
                            && csv.lines().anyMatch(l -> l.startsWith(two.getApplicationNumber()) && l.endsWith(",2,No")),
                    Path.of(run.filePath()).getFileName().toString());
            e.check.expect("Status not changed by the utility", e.reload(three).getStatus() == ApplicationStatus.UNDER_REVIEW, e.reload(three).getStatus().name());
        }));
        d.add(new Def(new Scenario("S11", "Repeat utility execution", "Assignment: Utility; scenario 11"), e -> {
            LoanApplication a = e.draft(e.customer(), Product.PERSONAL, "100000", 12, "30000", "5000");
            e.submit(a);
            e.exec("UPDATE loan_application SET submitted_at = ? WHERE application_id = ?", LocalDateTime.of(BUSINESS_DATE.minusDays(5), LocalTime.NOON), a.getApplicationId());
            int first = e.core.overdueUtility().run(TriggerType.MANUAL, "VERIFY.ADMIN").alertsCreated();
            int second = e.core.overdueUtility().run(TriggerType.MANUAL, "VERIFY.ADMIN").alertsCreated();
            e.check.expect("First run creates 1 alert, rerun creates 0", first == 1 && second == 0, "first " + first + ", second " + second);
            e.check.expect("Exactly one alert row for the application",
                    e.count("SELECT COUNT(*) FROM system_alerts WHERE application_id = ?", a.getApplicationId()) == 1,
                    e.count("SELECT COUNT(*) FROM system_alerts WHERE application_id = ?", a.getApplicationId()) + " alert(s)");
            LoanApplication d2 = e.creditApproved(e.customer());
            e.core.disbursementService().disburse(d2.getApplicationId(), null, null, e.dO);
            var c1 = e.core.corePushUtility().runCycle(TriggerType.MANUAL, "VERIFY.ADMIN");
            var c2 = e.core.corePushUtility().runCycle(TriggerType.MANUAL, "VERIFY.ADMIN");
            e.check.expect("CoreDataPush pushes the application, rerun pushes nothing new",
                    c1.pushed() >= 1 && c2.pushed() == 0 && e.reload(d2).getStatus() == ApplicationStatus.EXIT,
                    "first cycle pushed " + c1.pushed() + ", second " + c2.pushed() + ", status " + e.reload(d2).getStatus());
            e.check.expect("No duplicate core rows", e.count("SELECT COUNT(*) FROM ng_core_banking WHERE application_id = ?", d2.getApplicationId()) == 1,
                    e.count("SELECT COUNT(*) FROM ng_core_banking WHERE application_id = ?", d2.getApplicationId()) + " row(s)");
            var rec = e.core.reconciliationService().reconcile();
            e.check.expect("Reconciliation: missing 0, duplicates 0", rec.missing() == 0 && rec.duplicates() == 0,
                    "missing " + rec.missing() + ", duplicates " + rec.duplicates() + ", core rows " + rec.coreRows());
            e.recordHistory(d2);
        }));
        d.add(new Def(new Scenario("S12", "Persistence after restart", "Assignment: Database; scenario 12"), e -> {
        }));
        d.add(new Def(new Scenario("S13", "Missing rejection reason", "Assignment PDF test list"), e -> {
            LoanApplication a = e.draft(e.customer(), Product.PERSONAL, "100000", 12, "30000", "5000");
            e.submit(a);
            e.check.expectThrows("Blank reason -> validation error", com.sanchay.los.model.exception.ValidationException.class,
                    () -> e.core.reviewService().reject(a.getApplicationId(), "  ", e.rv));
            e.check.expectThrows("9-character reason -> validation error", com.sanchay.los.model.exception.ValidationException.class,
                    () -> e.core.reviewService().reject(a.getApplicationId(), "too short", e.rv));
            e.check.expect("Status unchanged", e.reload(a).getStatus() == ApplicationStatus.UNDER_REVIEW, e.reload(a).getStatus().name());
        }));
        d.add(new Def(new Scenario("S14", "EDUCATION with a co-borrower", "Assignment: Product rules"), e -> {
            Customer c = e.customer();
            LoanApplication a = e.core.applicationService().createDraft(new ApplicationInput(c.getCustomerId(), Product.EDUCATION, "BR002",
                    new BigDecimal("300000"), 60, new BigDecimal("50000"), BigDecimal.ZERO, "Subrata Banerjee", "FATHER"), e.lo);
            var out = e.submit(a);
            e.check.expect("Rejected with 'Co-borrower not allowed for EDUCATION'", !out.result().eligible() && out.result().violations().stream()
                    .anyMatch(v -> v.message().equals("Co-borrower not allowed for EDUCATION")), out.application().getStatus() + " "
                    + out.result().violations().stream().map(v -> v.message()).toList());
            e.recordHistory(a);
        }));
        return d;
    }

    // evidence

    /** Writes a self-contained, timestamped HTML evidence report and returns its path. */
    public static Path writeEvidence(List<ScenarioResult> results, Path dir, LocalDateTime when, String brand) {
        try {
            Files.createDirectories(dir);
            Path file = dir.resolve("verification_" + STAMP.format(when) + ".html");
            StringBuilder h = new StringBuilder();
            long passed = results.stream().filter(ScenarioResult::passed).count();
            h.append("<!doctype html><html lang=\"en\"><head><meta charset=\"utf-8\"><title>").append(esc(brand))
                    .append(" verification evidence</title><style>")
                    .append("body{font:14px/1.5 'IBM Plex Sans',system-ui,sans-serif;color:#0E1A2B;background:#F6F4EF;margin:32px}")
                    .append("h1{font-family:'Source Serif 4',Georgia,serif;font-weight:600}table{border-collapse:collapse;width:100%;background:#fff}")
                    .append("td,th{border-bottom:1px solid #E3DED3;padding:6px 8px;text-align:left;vertical-align:top}")
                    .append(".pass{color:#2F6B3A;font-weight:600}.fail{color:#A23B2A;font-weight:600}code,pre{font-family:'IBM Plex Mono',monospace;font-size:12px}")
                    .append("section{background:#fff;border:1px solid #E3DED3;border-radius:10px;padding:16px;margin:16px 0}</style></head><body>");
            h.append("<h1>").append(esc(brand)).append(" - Verification evidence</h1><p>Generated ")
                    .append(DateTimeFormatter.ofPattern("dd MMM yyyy, HH:mm:ss").format(when)).append(" IST against the isolated schema ")
                    .append("<code>los_verify</code> (business date ").append(BUSINESS_DATE).append("). <b>")
                    .append(passed).append(" / ").append(results.size()).append(" scenarios passed.</b></p><table><tr><th>ID</th><th>Scenario</th><th>Requirement</th><th>Result</th><th>ms</th></tr>");
            for (ScenarioResult r : results) {
                h.append("<tr><td>").append(r.id()).append("</td><td>").append(esc(r.title())).append("</td><td>").append(esc(r.requirement()))
                        .append("</td><td class=\"").append(r.passed() ? "pass\">PASS" : "fail\">FAIL").append("</td><td>").append(r.durationMs()).append("</td></tr>");
            }
            h.append("</table>");
            for (ScenarioResult r : results) {
                h.append("<section><h2>").append(r.id()).append(" ").append(esc(r.title())).append(" <span class=\"")
                        .append(r.passed() ? "pass\">PASS" : "fail\">FAIL").append("</span></h2><table><tr><th>Expected</th><th>Actual</th></tr>");
                for (int i = 0; i < r.expected().size(); i++) {
                    h.append("<tr><td>").append(esc(r.expected().get(i))).append("</td><td><code>").append(esc(r.actual().get(i))).append("</code></td></tr>");
                }
                h.append("</table>");
                if (r.error() != null) {
                    h.append("<p class=\"fail\">").append(esc(r.error())).append("</p>");
                }
                if (!r.history().isEmpty()) {
                    h.append("<h3>application_history rows</h3><pre>");
                    r.history().forEach(x -> h.append(esc(x)).append('\n'));
                    h.append("</pre>");
                }
                h.append("</section>");
            }
            h.append("</body></html>");
            Files.writeString(file, h.toString(), StandardCharsets.UTF_8);
            return file;
        } catch (IOException e) {
            throw new UncheckedIOException("Could not write evidence report", e);
        }
    }

    private static String esc(String s) {
        return s == null ? "" : s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;");
    }

    /** Summary counts per scenario id, for UIs. */
    public static Map<String, Boolean> summary(List<ScenarioResult> results) {
        Map<String, Boolean> m = new LinkedHashMap<>();
        results.forEach(r -> m.put(r.id(), r.passed()));
        return m;
    }
}
