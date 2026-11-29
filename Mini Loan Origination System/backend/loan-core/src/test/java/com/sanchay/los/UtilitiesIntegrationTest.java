package com.sanchay.los;

import com.sanchay.los.model.ApplicationStatus;
import com.sanchay.los.model.LoanApplication;
import com.sanchay.los.model.ReconciliationReport;
import com.sanchay.los.model.RunResult;
import com.sanchay.los.model.TriggerType;
import com.sanchay.los.model.UtilityRun;
import com.sanchay.los.service.FaultInjector;
import com.sanchay.los.support.IntegrationTestBase;
import com.sanchay.los.utility.scheduler.CoreDataPushUtility;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;

/** Scenarios 10 and 11 plus the CoreDataPush two-phase / crash-recovery guarantees. */
class UtilitiesIntegrationTest extends IntegrationTestBase {

    private LoanApplication underReviewSubmittedDaysAgo(int days) {
        LoanApplication a = eligibleDraft(customer());
        submit(a);
        exec("UPDATE loan_application SET submitted_at = ? WHERE application_id = ?",
                LocalDateTime.of(TODAY.minusDays(days), java.time.LocalTime.of(18, 30)), a.getApplicationId());
        return a;
    }

    @Test
    @DisplayName("S10 reviews waiting exactly 2 days are not overdue; 3 days are overdue (alert + CSV Yes)")
    void s10_overdueBoundary() throws Exception {
        LoanApplication two = underReviewSubmittedDaysAgo(2);
        LoanApplication three = underReviewSubmittedDaysAgo(3);
        UtilityRun run = core.scheduler().runOverdueNow("ADMIN.TEST");
        assertThat(run.result()).isEqualTo(RunResult.SUCCESS);
        assertThat(run.applicationsProcessed()).isEqualTo(2);
        assertThat(run.alertsCreated()).isEqualTo(1);
        assertThat(count("SELECT COUNT(*) FROM system_alerts WHERE application_id = ?", three.getApplicationId())).isEqualTo(1);
        assertThat(count("SELECT COUNT(*) FROM system_alerts WHERE application_id = ?", two.getApplicationId())).isZero();
        assertThat(reload(three).getStatus()).isEqualTo(ApplicationStatus.UNDER_REVIEW);

        Path csv = Path.of(run.filePath());
        assertThat(csv.getFileName().toString()).isEqualTo("pending_reviews_20261126.csv");
        List<String> lines = Files.readAllLines(csv, StandardCharsets.UTF_8);
        assertThat(lines.get(0)).endsWith("ApplicationNumber,CustomerId,CustomerName,Mobile,Product,Branch,RequestedAmount,EMI,FOIR,SubmittedAt,DaysWaiting,OverdueFlag");
        assertThat(lines).anySatisfy(l -> assertThat(l).startsWith(three.getApplicationNumber()).endsWith(",3,Yes"));
        assertThat(lines).anySatisfy(l -> assertThat(l).startsWith(two.getApplicationNumber()).endsWith(",2,No"));
        assertThat(String.join("\n", lines)).contains("\"1,00,000.00\"").contains("\"8,884.88\"").doesNotContain(customerMobile(three));
    }

    private String customerMobile(LoanApplication a) {
        return core.customerService().get(a.getCustomerId()).getMobile();
    }

    @Test
    @DisplayName("Example from the brief: submitted 23 Oct, business date 26 Oct -> 3 days -> overdue")
    void businessDateOverride() {
        LoanApplication a = eligibleDraft(customer());
        submit(a);
        exec("UPDATE loan_application SET submitted_at = '2026-10-23 17:00:00' WHERE application_id = ?", a.getApplicationId());
        core.settingsService().setBusinessDate(java.time.LocalDate.of(2026, 10, 26), admin);
        UtilityRun run = core.scheduler().runOverdueNow("ADMIN.TEST");
        assertThat(run.alertsCreated()).isEqualTo(1);
        assertThat(run.filePath()).endsWith("pending_reviews_20261026.csv");
        assertThat(core.clock().isOverridden()).isTrue();
        assertThat(count("SELECT COUNT(*) FROM audit_log WHERE event_type = 'BUSINESS_DATE_CHANGE'")).isEqualTo(1);
    }

    @Test
    @DisplayName("S11 repeat execution: alert count unchanged, no duplicate alerts")
    void s11_rerunIsIdempotent() {
        underReviewSubmittedDaysAgo(5);
        underReviewSubmittedDaysAgo(4);
        assertThat(core.scheduler().runOverdueNow("A").alertsCreated()).isEqualTo(2);
        assertThat(core.scheduler().runOverdueNow("A").alertsCreated()).isZero();
        assertThat(core.overdueUtility().run(TriggerType.SCHEDULED, "SYSTEM:SCHEDULER").alertsCreated()).isZero();
        assertThat(count("SELECT COUNT(*) FROM system_alerts")).isEqualTo(2);
        assertThat(count("SELECT COUNT(*) FROM utility_run WHERE utility_name = 'OVERDUE_REVIEW' AND result = 'SUCCESS'")).isEqualTo(3);
    }

    @Test
    @DisplayName("Overdue utility: a concurrent run is SKIPPED, never doubled")
    void overdueConcurrencyGuard() throws Exception {
        underReviewSubmittedDaysAgo(4);
        ExecutorService pool = Executors.newFixedThreadPool(4);
        CountDownLatch go = new CountDownLatch(1);
        List<Future<UtilityRun>> futures = new java.util.ArrayList<>();
        for (int i = 0; i < 4; i++) {
            futures.add(pool.submit(() -> {
                go.await();
                return core.overdueUtility().run(TriggerType.MANUAL, "T");
            }));
        }
        go.countDown();
        int created = 0;
        for (Future<UtilityRun> f : futures) {
            created += f.get().alertsCreated();
        }
        pool.shutdown();
        assertThat(created).isEqualTo(1);
        assertThat(count("SELECT COUNT(*) FROM system_alerts")).isEqualTo(1);
    }

    @Test
    @DisplayName("CoreDataPush: DISBURSED -> CORE_BANKING_PUSH -> EXIT with one core row; rerun pushes nothing")
    void corePushHappyPathAndRerun() {
        LoanApplication a = creditApproved(customer());
        disburse(a);
        CoreDataPushUtility.CycleResult r = core.scheduler().runCorePushNow("ADMIN.TEST");
        assertThat(r.claimed()).isEqualTo(1);
        assertThat(r.pushed()).isEqualTo(1);
        assertThat(reload(a).getStatus()).isEqualTo(ApplicationStatus.EXIT);
        assertThat(core.applicationService().history(a.getApplicationId())).extracting("action").map(Object::toString)
                .endsWith("DISBURSE", "CORE_PUSH_CLAIM", "CORE_PUSH_COMPLETE");
        var rec = core.reconciliationService().coreRecord(a.getApplicationId()).orElseThrow();
        assertThat(rec.kycDetails()).startsWith("PAN XXXXXX").contains("AADHAAR XXXX XXXX");
        assertThat(rec.disbursedAmount()).isEqualByComparingTo("100000.00");

        CoreDataPushUtility.CycleResult again = core.scheduler().runCorePushNow("ADMIN.TEST");
        assertThat(again.pushed() + again.recovered() + again.claimed()).isZero();
        assertThat(count("SELECT COUNT(*) FROM ng_core_banking")).isEqualTo(1);
        // idle scheduled cycles are not logged; manual runs are
        core.corePushUtility().runCycle(TriggerType.SCHEDULED, CoreDataPushUtility.ACTOR);
        assertThat(count("SELECT COUNT(*) FROM utility_run WHERE utility_name = 'CORE_DATA_PUSH'")).isEqualTo(2);

        ReconciliationReport rep = core.reconciliationService().reconcile();
        assertThat(rep.healthy()).isTrue();
        assertThat(rep.missing()).isZero();
        assertThat(rep.duplicates()).isZero();
        assertThat(rep.coreRows()).isEqualTo(1);
    }

    @Test
    @DisplayName("Crash between phases: stuck CORE_BANKING_PUSH with no core row is pushed next cycle")
    void crashAfterClaim() {
        LoanApplication a = creditApproved(customer());
        disburse(a);
        exec("UPDATE loan_application SET status = 'CORE_BANKING_PUSH', version = version + 1 WHERE application_id = ?", a.getApplicationId());
        var r = core.scheduler().runCorePushNow("T");
        assertThat(r.pushed()).isEqualTo(1);
        assertThat(reload(a).getStatus()).isEqualTo(ApplicationStatus.EXIT);
        assertThat(count("SELECT COUNT(*) FROM ng_core_banking WHERE application_id = ?", a.getApplicationId())).isEqualTo(1);
    }

    @Test
    @DisplayName("Crash after the core row committed but before EXIT: next run only moves to EXIT, no duplicate")
    void crashAfterCoreInsert() {
        LoanApplication a = creditApproved(customer());
        disburse(a);
        core.faultInjector().arm(FaultInjector.Point.CORE_PUSH);
        var failed = core.scheduler().runCorePushNow("T");
        assertThat(failed.failed()).isEqualTo(1);
        LoanApplication stuck = reload(a);
        assertThat(stuck.getStatus()).isEqualTo(ApplicationStatus.CORE_BANKING_PUSH);
        assertThat(stuck.getCorePushAttempts()).isEqualTo(1);
        assertThat(stuck.getCorePushLastError()).contains("FaultInjectedException").contains("CORE_PUSH");
        assertThat(core.reconciliationService().reconcile().stuck()).hasSize(1);
        // simulate: the previous attempt had committed the core row before crashing
        exec("""
                INSERT INTO ng_core_banking (customer_id, customer_code, application_id, application_number, customer_name, address,
                  date_of_birth, kyc_details, approved_amount, disbursed_amount, disbursed_date, disbursement_reference, pushed_at)
                SELECT la.customer_id, cu.customer_code, la.application_id, la.application_number, cu.full_name, 'addr',
                       cu.date_of_birth, 'PAN XXXXXX', la.approved_amount, d.amount, DATE(d.disbursed_at), d.reference, NOW()
                FROM loan_application la JOIN customer cu ON cu.customer_id = la.customer_id
                JOIN disbursement d ON d.application_id = la.application_id WHERE la.application_id = ?
                """, a.getApplicationId());
        exec("UPDATE loan_application SET core_push_next_attempt_at = NULL WHERE application_id = ?", a.getApplicationId());
        var recovered = core.scheduler().runCorePushNow("T");
        assertThat(recovered.recovered()).isEqualTo(1);
        assertThat(reload(a).getStatus()).isEqualTo(ApplicationStatus.EXIT);
        assertThat(count("SELECT COUNT(*) FROM ng_core_banking WHERE application_id = ?", a.getApplicationId())).isEqualTo(1);
        assertThat(core.reconciliationService().reconcile().healthy()).isTrue();
    }

    @Test
    @DisplayName("Concurrency: two threads disbursing the same application -> exactly one succeeds")
    void concurrentDisbursement() throws Exception {
        LoanApplication a = creditApproved(customer());
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch go = new CountDownLatch(1);
        List<Future<Boolean>> results = new java.util.ArrayList<>();
        for (int i = 0; i < 2; i++) {
            results.add(pool.submit(() -> {
                go.await();
                try {
                    disburse(a);
                    return true;
                } catch (RuntimeException e) {
                    return false;
                }
            }));
        }
        go.countDown();
        int ok = 0;
        for (Future<Boolean> f : results) {
            ok += f.get() ? 1 : 0;
        }
        pool.shutdown();
        assertThat(ok).isEqualTo(1);
        assertThat(count("SELECT COUNT(*) FROM disbursement WHERE application_id = ?", a.getApplicationId())).isEqualTo(1);
        assertThat(count("SELECT COUNT(*) FROM application_history WHERE application_id = ? AND action = 'DISBURSE'", a.getApplicationId())).isEqualTo(1);
    }

    @Test
    @DisplayName("Idempotency-Key: a retried disbursement returns the original result")
    void idempotentRetry() throws Exception {
        LoanApplication a = creditApproved(customer());
        var svc = core.disbursementService();
        var first = svc.disburse(a.getApplicationId(), null, "retry-key-0001", dO);
        var second = svc.disburse(a.getApplicationId(), null, "retry-key-0001", dO);
        assertThat(first.replayed()).isFalse();
        assertThat(second.replayed()).isTrue();
        assertThat(second.disbursement().reference()).isEqualTo(first.disbursement().reference());
        assertThat(count("SELECT COUNT(*) FROM disbursement")).isEqualTo(1);

        LoanApplication b = creditApproved(customer());
        ExecutorService pool = Executors.newFixedThreadPool(3);
        CountDownLatch go = new CountDownLatch(1);
        List<Future<String>> refs = new java.util.ArrayList<>();
        for (int i = 0; i < 3; i++) {
            refs.add(pool.submit(() -> {
                go.await();
                return svc.disburse(b.getApplicationId(), null, "double-click-key-42", dO).disbursement().reference();
            }));
        }
        go.countDown();
        String r0 = refs.get(0).get();
        assertThat(refs.get(1).get()).isEqualTo(r0);
        assertThat(refs.get(2).get()).isEqualTo(r0);
        pool.shutdown();
        assertThat(count("SELECT COUNT(*) FROM disbursement WHERE application_id = ?", b.getApplicationId())).isEqualTo(1);
    }

    @Test
    @DisplayName("S12 persistence: data survives a restart of the application context")
    void s12_persistenceAcrossRestart() throws Exception {
        LoanApplication a = creditApproved(customer());
        disburse(a);
        core.scheduler().runCorePushNow("T");
        underReviewSubmittedDaysAgo(6);
        core.scheduler().runOverdueNow("T");
        long apps = count("SELECT COUNT(*) FROM loan_application");
        long alerts = count("SELECT COUNT(*) FROM system_alerts");
        long runs = count("SELECT COUNT(*) FROM utility_run");
        String[] db = database();
        core.close();
        // restart without cleaning the schema
        core = new com.sanchay.los.config.CoreContext(core.props(), clock(), db[0], false);
        assertThat(count("SELECT COUNT(*) FROM loan_application")).isEqualTo(apps);
        assertThat(count("SELECT COUNT(*) FROM system_alerts")).isEqualTo(alerts);
        assertThat(count("SELECT COUNT(*) FROM utility_run")).isEqualTo(runs);
        assertThat(reload(a).getStatus()).isEqualTo(ApplicationStatus.EXIT);
    }
}
