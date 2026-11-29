package com.sanchay.los.utility.scheduler;

import com.sanchay.los.dao.CoreBankingDao;
import com.sanchay.los.dao.CustomerDao;
import com.sanchay.los.dao.DisbursementDao;
import com.sanchay.los.dao.HistoryDao;
import com.sanchay.los.dao.LoanApplicationDao;
import com.sanchay.los.dao.TransactionManager;
import com.sanchay.los.dao.UtilityRunDao;
import com.sanchay.los.model.ApplicationStatus;
import com.sanchay.los.model.CoreBankingRecord;
import com.sanchay.los.model.Customer;
import com.sanchay.los.model.Disbursement;
import com.sanchay.los.model.HistoryAction;
import com.sanchay.los.model.LoanApplication;
import com.sanchay.los.model.RunResult;
import com.sanchay.los.model.TriggerType;
import com.sanchay.los.model.UtilityName;
import com.sanchay.los.model.UtilityRun;
import com.sanchay.los.service.BusinessClock;
import com.sanchay.los.service.FaultInjector;
import com.sanchay.los.utility.IndianCurrencyFormatter;
import com.sanchay.los.utility.PiiMasker;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.sql.Connection;
import java.time.LocalDateTime;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.locks.ReentrantLock;

/**
 * CoreDataPush utility: pushes every DISBURSED application into NG_CORE_BANKING, two-phase and crash-safe.
 * <pre>
 * Tx 1 (claim):  SELECT ... WHERE status='DISBURSED' ... FOR UPDATE SKIP LOCKED
 *                -> DISBURSED to CORE_BANKING_PUSH + history          (actor SYSTEM:CORE_DATA_PUSH)
 * Tx 2 (per application): INSERT ng_core_banking (idempotent on UNIQUE application_id), verify the row,
 *                -> CORE_BANKING_PUSH to EXIT + history
 *     on failure: roll back Tx 2, increment core_push_attempts, store the error, retry next cycle with backoff
 * </pre>
 * Each cycle also picks up CORE_BANKING_PUSH rows left by an earlier crash. If a previous attempt had already
 * committed the core row, the insert is a no-op and the application simply moves to EXIT: no misses, no duplicates.
 */
public class CoreDataPushUtility {
    private static final Logger log = LoggerFactory.getLogger(CoreDataPushUtility.class);
    public static final String ACTOR = ApplicationStatus.SYSTEM_CORE_PUSH_ACTOR;

    private final TransactionManager tx;
    private final LoanApplicationDao applications;
    private final CustomerDao customers;
    private final DisbursementDao disbursements;
    private final CoreBankingDao core;
    private final HistoryDao history;
    private final UtilityRunDao runs;
    private final BusinessClock clock;
    private final FaultInjector faults;
    private final int batchSize;
    private final int maxBackoffSeconds;
    private final ReentrantLock localLock = new ReentrantLock();
    private final AtomicReference<LocalDateTime> lastCycleAt = new AtomicReference<>();

    /** Outcome of one cycle (also returned for idle cycles that are not logged to utility_run). */
    public record CycleResult(int claimed, int pushed, int recovered, int failed, Optional<UtilityRun> run) {
    }

    public CoreDataPushUtility(TransactionManager tx, LoanApplicationDao applications, CustomerDao customers,
                               DisbursementDao disbursements, CoreBankingDao core, HistoryDao history, UtilityRunDao runs,
                               BusinessClock clock, FaultInjector faults, int batchSize, int maxBackoffSeconds) {
        this.tx = tx;
        this.applications = applications;
        this.customers = customers;
        this.disbursements = disbursements;
        this.core = core;
        this.history = history;
        this.runs = runs;
        this.clock = clock;
        this.faults = faults;
        this.batchSize = batchSize;
        this.maxBackoffSeconds = maxBackoffSeconds;
    }

    /** Wall-clock time of the last completed cycle (heartbeat for the UI). */
    public Optional<LocalDateTime> lastCycleAt() {
        return Optional.ofNullable(lastCycleAt.get());
    }

    public CycleResult runCycle(TriggerType trigger, String triggeredBy) {
        LocalDateTime started = clock.now();
        if (!localLock.tryLock()) {
            Optional<UtilityRun> run = trigger == TriggerType.MANUAL
                    ? Optional.of(log(trigger, triggeredBy, started, RunResult.SKIPPED, 0, "A cycle is already running"))
                    : Optional.empty();
            return new CycleResult(0, 0, 0, 0, run);
        }
        try {
            List<Long> claimed = claim();
            Set<Long> due = new LinkedHashSet<>(claimed);
            due.addAll(tx.read(c -> applications.findPushDue(c, clock.now(), batchSize)));
            int pushed = 0;
            int recovered = 0;
            int failed = 0;
            String lastError = null;
            for (long id : due) {
                try {
                    PushOutcome o = pushOne(id);
                    if (o == PushOutcome.PUSHED) {
                        pushed++;
                    } else if (o == PushOutcome.RECOVERED) {
                        recovered++;
                    }
                } catch (RuntimeException e) {
                    failed++;
                    lastError = e.getMessage();
                    recordFailure(id, e);
                }
            }
            int processed = pushed + recovered + failed;
            Optional<UtilityRun> run = Optional.empty();
            if (processed > 0 || trigger == TriggerType.MANUAL) {
                RunResult result = failed == 0 ? RunResult.SUCCESS : (pushed + recovered > 0 ? RunResult.PARTIAL : RunResult.FAILED);
                String msg = failed == 0 ? null : failed + " failed; last error: " + lastError;
                run = Optional.of(log(trigger, triggeredBy, started, result, pushed + recovered, msg));
                log.info("CoreDataPush cycle ({}): claimed {}, pushed {}, recovered {}, failed {}", trigger,
                        claimed.size(), pushed, recovered, failed);
            }
            lastCycleAt.set(clock.systemNow());
            return new CycleResult(claimed.size(), pushed, recovered, failed, run);
        } finally {
            localLock.unlock();
        }
    }

    /** Tx 1: claim DISBURSED rows that no other instance is processing. */
    List<Long> claim() {
        return tx.inTransaction(t -> {
            Connection c = t.connection();
            List<LoanApplication> batch = applications.lockDisbursedBatch(c, batchSize);
            LocalDateTime now = clock.now();
            for (LoanApplication a : batch) {
                a.getStatus().assertTransition(ApplicationStatus.CORE_BANKING_PUSH, ACTOR);
                if (applications.transition(c, a.getApplicationId(), ApplicationStatus.DISBURSED,
                        ApplicationStatus.CORE_BANKING_PUSH, ACTOR, now, a.getVersion()) == 1) {
                    history.insert(c, a.getApplicationId(), HistoryAction.CORE_PUSH_CLAIM, ApplicationStatus.DISBURSED,
                            ApplicationStatus.CORE_BANKING_PUSH, ACTOR, now, "Claimed for push to NG_CORE_BANKING");
                }
            }
            return batch.stream().map(LoanApplication::getApplicationId).toList();
        });
    }

    enum PushOutcome { PUSHED, RECOVERED, SKIPPED }

    /** Tx 2: push one application and move it to EXIT. */
    PushOutcome pushOne(long applicationId) {
        return tx.inTransaction(t -> {
            Connection c = t.connection();
            Optional<LoanApplication> locked = applications.lockForPush(c, applicationId);
            if (locked.isEmpty()) {
                return PushOutcome.SKIPPED;
            }
            LoanApplication a = locked.get();
            Customer cu = customers.findById(c, a.getCustomerId()).orElseThrow();
            Disbursement d = disbursements.findByApplication(c, applicationId)
                    .orElseThrow(() -> new IllegalStateException("No disbursement row for " + a.getApplicationNumber()));
            LocalDateTime now = clock.now();
            CoreBankingRecord rec = new CoreBankingRecord(0, cu.getCustomerId(), cu.getCustomerCode(), applicationId,
                    a.getApplicationNumber(), cu.getFullName(), cu.formattedAddress(), cu.getDateOfBirth(),
                    PiiMasker.kycSummary(cu.getPan(), cu.getAadhaarLast4()), a.getApprovedAmount(), d.amount(),
                    d.disbursedAt().toLocalDate(), d.reference(), now);
            boolean created = core.insertIfAbsent(c, rec);
            CoreBankingRecord stored = core.findByApplication(c, applicationId)
                    .orElseThrow(() -> new IllegalStateException("Core row missing after insert for " + a.getApplicationNumber()));
            if (stored.disbursedAmount().compareTo(d.amount()) != 0 || !stored.disbursementReference().equals(d.reference())) {
                throw new IllegalStateException("Core row for " + a.getApplicationNumber() + " does not match the disbursement");
            }
            faults.checkpoint(FaultInjector.Point.CORE_PUSH);
            a.getStatus().assertTransition(ApplicationStatus.EXIT, ACTOR);
            if (applications.transition(c, applicationId, ApplicationStatus.CORE_BANKING_PUSH, ApplicationStatus.EXIT,
                    ACTOR, now, a.getVersion()) == 0) {
                throw new IllegalStateException("Concurrent change while pushing " + a.getApplicationNumber());
            }
            history.insert(c, applicationId, HistoryAction.CORE_PUSH_COMPLETE, ApplicationStatus.CORE_BANKING_PUSH,
                    ApplicationStatus.EXIT, ACTOR, now, (created ? "Pushed to NG_CORE_BANKING" :
                            "NG_CORE_BANKING row already present from an earlier attempt (recovered, no duplicate)")
                            + ": " + IndianCurrencyFormatter.rupees(d.amount()) + ", ref " + d.reference());
            return created ? PushOutcome.PUSHED : PushOutcome.RECOVERED;
        });
    }

    private void recordFailure(long applicationId, RuntimeException e) {
        try {
            int attempts = tx.read(c -> applications.findById(c, applicationId).map(LoanApplication::getCorePushAttempts).orElse(0));
            long backoff = Math.min(maxBackoffSeconds, 15L << Math.min(attempts, 10));
            LocalDateTime next = clock.now().plusSeconds(backoff);
            tx.run(t -> {
                applications.recordPushFailure(t.connection(), applicationId, e.getClass().getSimpleName() + ": " + e.getMessage(), next);
                return null;
            });
            log.warn("Core push failed for application {} (attempt {}), retry after {}s: {}", applicationId, attempts + 1,
                    backoff, e.getMessage());
        } catch (RuntimeException inner) {
            log.error("Could not record core push failure for {}", applicationId, inner);
        }
    }

    private UtilityRun log(TriggerType trigger, String by, LocalDateTime started, RunResult result, int processed, String error) {
        LocalDateTime done = clock.now();
        long id = tx.inTransaction(t -> runs.insert(t.connection(), UtilityName.CORE_DATA_PUSH, trigger, started, done, result,
                processed, 0, null, error, by));
        return new UtilityRun(id, UtilityName.CORE_DATA_PUSH, trigger, started, done, result, processed, 0, null, error, by);
    }
}
