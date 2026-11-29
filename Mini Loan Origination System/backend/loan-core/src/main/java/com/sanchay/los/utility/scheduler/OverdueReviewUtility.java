package com.sanchay.los.utility.scheduler;

import com.sanchay.los.dao.AlertDao;
import com.sanchay.los.dao.Jdbc;
import com.sanchay.los.dao.LoanApplicationDao;
import com.sanchay.los.dao.TransactionManager;
import com.sanchay.los.dao.UtilityRunDao;
import com.sanchay.los.model.AlertType;
import com.sanchay.los.model.LoanApplication;
import com.sanchay.los.model.RunResult;
import com.sanchay.los.model.TriggerType;
import com.sanchay.los.model.UtilityName;
import com.sanchay.los.model.UtilityRun;
import com.sanchay.los.service.BusinessClock;
import com.sanchay.los.service.SystemSettingsService;
import com.sanchay.los.utility.CsvWriter;
import com.sanchay.los.utility.IndianCurrencyFormatter;
import com.sanchay.los.utility.PiiMasker;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Overdue Review Utility. The SAME method runs for the daily schedule and for "Run Utility Now".
 * <ol>
 *   <li>Find every UNDER_REVIEW application.</li>
 *   <li>Days waiting = ChronoUnit.DAYS.between(submitted date, business date). Overdue when greater than the threshold (2).</li>
 *   <li>Insert one REVIEW_OVERDUE alert per overdue application (UNIQUE key makes reruns no-ops; only new alerts are counted).</li>
 *   <li>Export all pending reviews to exports/pending_reviews_{yyyyMMdd}.csv (temp file + atomic move).</li>
 *   <li>Record a utility_run row. Application status is never changed.</li>
 * </ol>
 * Concurrency: in-JVM ReentrantLock.tryLock() plus MySQL GET_LOCK so two app instances never run it together.
 */
public class OverdueReviewUtility {
    private static final Logger log = LoggerFactory.getLogger(OverdueReviewUtility.class);
    public static final String DB_LOCK = "overdue_utility";
    private static final DateTimeFormatter CSV_TIME = DateTimeFormatter.ofPattern("dd MMM yyyy HH:mm", Locale.ENGLISH);
    public static final List<String> CSV_HEADER = List.of("ApplicationNumber", "CustomerId", "CustomerName", "Mobile",
            "Product", "Branch", "RequestedAmount", "EMI", "FOIR", "SubmittedAt", "DaysWaiting", "OverdueFlag");

    private final TransactionManager tx;
    private final LoanApplicationDao applications;
    private final AlertDao alerts;
    private final UtilityRunDao runs;
    private final BusinessClock clock;
    private final SystemSettingsService settings;
    private final Path exportsDir;
    private final ReentrantLock localLock = new ReentrantLock();

    public OverdueReviewUtility(TransactionManager tx, LoanApplicationDao applications, AlertDao alerts, UtilityRunDao runs,
                                BusinessClock clock, SystemSettingsService settings, Path exportsDir) {
        this.tx = tx;
        this.applications = applications;
        this.alerts = alerts;
        this.runs = runs;
        this.clock = clock;
        this.settings = settings;
        this.exportsDir = exportsDir;
    }

    /** Calendar days waiting, as used by the utility, the review queue and report R4. */
    public static long daysWaiting(LocalDateTime submittedAt, LocalDate businessDate) {
        return ChronoUnit.DAYS.between(submittedAt.toLocalDate(), businessDate);
    }

    public static boolean isOverdue(long daysWaiting, int thresholdDays) {
        return daysWaiting > thresholdDays;
    }

    public UtilityRun run(TriggerType trigger, String triggeredBy) {
        LocalDateTime started = clock.now();
        if (!localLock.tryLock()) {
            return skipped(trigger, triggeredBy, started, "Another run is in progress in this instance");
        }
        try (Connection lockConn = tx.dataSource().getConnection()) {
            if (!acquireDbLock(lockConn)) {
                return skipped(trigger, triggeredBy, started, "Another instance holds the " + DB_LOCK + " lock");
            }
            try {
                return execute(trigger, triggeredBy, started);
            } finally {
                releaseDbLock(lockConn);
            }
        } catch (SQLException e) {
            log.error("Overdue utility could not obtain a database connection", e);
            return record(trigger, triggeredBy, started, RunResult.FAILED, 0, 0, null, e.getMessage());
        } finally {
            localLock.unlock();
        }
    }

    private UtilityRun execute(TriggerType trigger, String triggeredBy, LocalDateTime started) {
        long runId = tx.inTransaction(t -> runs.insert(t.connection(), UtilityName.OVERDUE_REVIEW, trigger, started, null,
                RunResult.RUNNING, 0, 0, null, null, triggeredBy));
        int processed = 0;
        int created = 0;
        String file = null;
        try {
            LocalDate businessDate = clock.today();
            int threshold = settings.overdueThresholdDays();
            List<LoanApplicationDao.PendingReview> pending = tx.read(applications::findPendingReviews);
            processed = pending.size();
            List<LoanApplication> overdue = pending.stream().map(LoanApplicationDao.PendingReview::application)
                    .filter(a -> isOverdue(daysWaiting(a.getSubmittedAt(), businessDate), threshold)).toList();
            LocalDateTime now = clock.now();
            created = tx.inTransaction(t -> {
                int n = 0;
                for (LoanApplication a : overdue) {
                    long days = daysWaiting(a.getSubmittedAt(), businessDate);
                    if (alerts.insertIfAbsent(t.connection(), a.getApplicationId(), AlertType.REVIEW_OVERDUE, businessDate,
                            a.getApplicationNumber() + " has been UNDER_REVIEW for " + days + " days (submitted "
                                    + a.getSubmittedAt().toLocalDate() + ", threshold " + threshold + " days)", now)) {
                        n++;
                    }
                }
                return n;
            });
            int alertsCreated = created;
            file = exportCsv(pending, businessDate, threshold).toString();
            log.info("Overdue review run ({}): {} pending, {} overdue, {} new alerts, file {}", trigger, processed,
                    overdue.size(), alertsCreated, file);
            return complete(runId, trigger, triggeredBy, started, RunResult.SUCCESS, processed, alertsCreated, file, null);
        } catch (RuntimeException e) {
            log.error("Overdue review run failed", e);
            RunResult result = created > 0 ? RunResult.PARTIAL : RunResult.FAILED;
            return complete(runId, trigger, triggeredBy, started, result, processed, created, file, e.getMessage());
        }
    }

    Path exportCsv(List<LoanApplicationDao.PendingReview> pending, LocalDate businessDate, int threshold) {
        List<List<String>> rows = new ArrayList<>();
        for (LoanApplicationDao.PendingReview p : pending) {
            LoanApplication a = p.application();
            long days = daysWaiting(a.getSubmittedAt(), businessDate);
            rows.add(List.of(a.getApplicationNumber(), a.getCustomerCode(), a.getCustomerName(), PiiMasker.mobile(p.mobile()),
                    a.getProduct().name(), a.getBranchCode(), IndianCurrencyFormatter.format(a.getRequestedAmount()),
                    IndianCurrencyFormatter.format(a.getProposedEmi()), IndianCurrencyFormatter.percent(a.getFoirPercentage()),
                    CSV_TIME.format(a.getSubmittedAt()), Long.toString(days), isOverdue(days, threshold) ? "Yes" : "No"));
        }
        Path target = exportsDir.resolve("pending_reviews_" + businessDate.format(DateTimeFormatter.BASIC_ISO_DATE) + ".csv");
        return CsvWriter.writeAtomically(target, CSV_HEADER, rows).toAbsolutePath().normalize();
    }

    private boolean acquireDbLock(Connection c) throws SQLException {
        return Jdbc.queryOne(c, "SELECT GET_LOCK(?, 0)", rs -> rs.getInt(1), DB_LOCK).orElse(0) == 1;
    }

    private void releaseDbLock(Connection c) {
        try {
            Jdbc.queryOne(c, "SELECT RELEASE_LOCK(?)", rs -> rs.getObject(1), DB_LOCK);
        } catch (SQLException e) {
            log.warn("Could not release {} lock (it is released when the connection closes)", DB_LOCK, e);
        }
    }

    private UtilityRun skipped(TriggerType trigger, String triggeredBy, LocalDateTime started, String reason) {
        log.info("Overdue review run skipped: {}", reason);
        return record(trigger, triggeredBy, started, RunResult.SKIPPED, 0, 0, null, reason);
    }

    private UtilityRun record(TriggerType trigger, String by, LocalDateTime started, RunResult result, int processed,
                              int alertsCreated, String file, String error) {
        LocalDateTime done = clock.now();
        long id = tx.inTransaction(t -> runs.insert(t.connection(), UtilityName.OVERDUE_REVIEW, trigger, started, done,
                result, processed, alertsCreated, file, error, by));
        return new UtilityRun(id, UtilityName.OVERDUE_REVIEW, trigger, started, done, result, processed, alertsCreated,
                file, error, by);
    }

    private UtilityRun complete(long runId, TriggerType trigger, String by, LocalDateTime started, RunResult result,
                                int processed, int alertsCreated, String file, String error) {
        LocalDateTime done = clock.now();
        tx.run(t -> {
            runs.complete(t.connection(), runId, done, result, processed, alertsCreated, file, error);
            return null;
        });
        return new UtilityRun(runId, UtilityName.OVERDUE_REVIEW, trigger, started, done, result, processed, alertsCreated,
                file, error, by);
    }
}
