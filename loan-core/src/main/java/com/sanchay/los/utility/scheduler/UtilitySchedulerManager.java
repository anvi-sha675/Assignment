package com.sanchay.los.utility.scheduler;

import com.sanchay.los.dao.TransactionManager;
import com.sanchay.los.dao.UtilityRunDao;
import com.sanchay.los.model.TriggerType;
import com.sanchay.los.model.UtilityName;
import com.sanchay.los.model.UtilityRun;
import com.sanchay.los.service.BusinessClock;
import com.sanchay.los.service.SystemSettingsService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;

// schedules both utilities, overdue daily at HH:mm and core push every N seconds
public class UtilitySchedulerManager implements AutoCloseable {
    private static final Logger log = LoggerFactory.getLogger(UtilitySchedulerManager.class);

    private final OverdueReviewUtility overdue;
    private final CoreDataPushUtility corePush;
    private final SystemSettingsService settings;
    private final BusinessClock clock;
    private final TransactionManager tx;
    private final UtilityRunDao runs;
    private final Path exportsDir;
    private final ScheduledExecutorService executor;
    private ScheduledFuture<?> overdueFuture;
    private ScheduledFuture<?> corePushFuture;
    private volatile LocalDateTime nextOverdueRun;
    private volatile boolean started;

    public record UtilityStatus(UtilityName name, boolean scheduled, String schedule, LocalDateTime nextRun,
                                Optional<UtilityRun> lastRun, List<UtilityRun> recentRuns, LocalDateTime lastHeartbeat) {
    }

    public record ExportFile(String name, long sizeBytes, LocalDateTime modifiedAt) {
    }

    public UtilitySchedulerManager(OverdueReviewUtility overdue, CoreDataPushUtility corePush, SystemSettingsService settings,
                                   BusinessClock clock, TransactionManager tx, UtilityRunDao runs, Path exportsDir) {
        this.overdue = overdue;
        this.corePush = corePush;
        this.settings = settings;
        this.clock = clock;
        this.tx = tx;
        this.runs = runs;
        this.exportsDir = exportsDir;
        this.executor = Executors.newScheduledThreadPool(2, new NamedThreadFactory());
        settings.onScheduleChange(this::reschedule);
    }

    public synchronized void start() {
        started = true;
        reschedule();
    }

    public boolean isStarted() {
        return started;
    }

    public synchronized void reschedule() {
        if (!started || executor.isShutdown()) {
            return;
        }
        SystemSettingsService.Schedule s = settings.schedule();
        if (overdueFuture != null) {
            overdueFuture.cancel(false);
        }
        if (corePushFuture != null) {
            corePushFuture.cancel(false);
        }
        long delayMs = millisUntil(s.overdueRunTime());
        nextOverdueRun = clock.systemNow().plusNanos(delayMs * 1_000_000L);
        overdueFuture = executor.scheduleAtFixedRate(() -> safely("overdue", () -> {
            nextOverdueRun = clock.systemNow().plusDays(1);
            overdue.run(TriggerType.SCHEDULED, "SYSTEM:SCHEDULER");
        }), delayMs, TimeUnit.DAYS.toMillis(1), TimeUnit.MILLISECONDS);
        corePushFuture = executor.scheduleWithFixedDelay(() -> safely("core-push",
                () -> corePush.runCycle(TriggerType.SCHEDULED, CoreDataPushUtility.ACTOR)), 5, s.corePushIntervalSeconds(), TimeUnit.SECONDS);
        log.info("Utilities scheduled: Overdue Review daily at {} IST (next {}), CoreDataPush every {}s",
                s.overdueRunTime(), nextOverdueRun, s.corePushIntervalSeconds());
    }

    long millisUntil(LocalTime time) {
        LocalDateTime now = clock.systemNow();
        LocalDateTime next = now.toLocalDate().atTime(time);
        if (!next.isAfter(now)) {
            next = next.plusDays(1);
        }
        return Duration.between(now, next).toMillis();
    }

    // run now uses the same method as the schedule
    public UtilityRun runOverdueNow(String user) {
        return overdue.run(TriggerType.MANUAL, user);
    }

    public CoreDataPushUtility.CycleResult runCorePushNow(String user) {
        return corePush.runCycle(TriggerType.MANUAL, user);
    }

    public UtilityStatus status(UtilityName name) {
        SystemSettingsService.Schedule s = settings.schedule();
        List<UtilityRun> recent = tx.read(c -> runs.findRecent(c, name, 25));
        if (name == UtilityName.OVERDUE_REVIEW) {
            return new UtilityStatus(name, started, "Daily at " + s.overdueRunTime() + " IST (overdue after "
                    + s.overdueThresholdDays() + " days)", started ? nextOverdueRun : null, recent.stream().findFirst(),
                    recent, null);
        }
        LocalDateTime heartbeat = corePush.lastCycleAt().orElse(null);
        return new UtilityStatus(name, started, "Every " + s.corePushIntervalSeconds() + " seconds",
                started && heartbeat != null ? heartbeat.plusSeconds(s.corePushIntervalSeconds()) : null,
                recent.stream().findFirst(), recent, heartbeat);
    }

    public List<ExportFile> exportFiles() {
        if (!Files.isDirectory(exportsDir)) {
            return List.of();
        }
        try (Stream<Path> files = Files.list(exportsDir)) {
            return files.filter(p -> p.getFileName().toString().matches("^pending_reviews_[0-9]{8}\\.csv$"))
                    .map(p -> {
                        try {
                            return new ExportFile(p.getFileName().toString(), Files.size(p),
                                    LocalDateTime.ofInstant(Files.getLastModifiedTime(p).toInstant(), clock.zone()));
                        } catch (IOException e) {
                            throw new UncheckedIOException(e);
                        }
                    })
                    .sorted((a, b) -> b.name().compareTo(a.name()))
                    .toList();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    // only whitelisted file names, blocks ../ paths
    public Optional<Path> exportFile(String name) {
        if (name == null || !name.matches("^pending_reviews_[0-9]{8}\\.csv$")) {
            return Optional.empty();
        }
        Path p = exportsDir.resolve(name).toAbsolutePath().normalize();
        if (!p.startsWith(exportsDir.toAbsolutePath().normalize()) || !Files.isRegularFile(p)) {
            return Optional.empty();
        }
        return Optional.of(p);
    }

    public boolean corePushHealthy() {
        return corePush.lastCycleAt().map(t -> t.isAfter(clock.systemNow().minusSeconds(
                Math.max(60, settings.schedule().corePushIntervalSeconds() * 4L)))).orElse(!started);
    }

    private static void safely(String name, Runnable r) {
        try {
            r.run();
        } catch (RuntimeException e) {
            // dont let an exception kill the scheduled task
            log.error("Scheduled utility {} failed", name, e);
        }
    }

    @Override
    public void close() {
        shutdown();
    }

    public synchronized void shutdown() {
        started = false;
        executor.shutdown();
        try {
            if (!executor.awaitTermination(30, TimeUnit.SECONDS)) {
                log.warn("Utilities did not finish within 30 s; forcing shutdown");
                executor.shutdownNow();
            }
        } catch (InterruptedException e) {
            executor.shutdownNow();
            Thread.currentThread().interrupt();
        }
        log.info("Utility scheduler stopped");
    }

    private static final class NamedThreadFactory implements ThreadFactory {
        private final AtomicInteger n = new AtomicInteger();

        @Override
        public Thread newThread(Runnable r) {
            Thread t = new Thread(r, "los-utility-" + n.incrementAndGet());
            t.setDaemon(true);
            return t;
        }
    }
}
