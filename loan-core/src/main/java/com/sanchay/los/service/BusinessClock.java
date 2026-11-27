package com.sanchay.los.service;

import com.sanchay.los.dao.SystemParameterDao;
import com.sanchay.los.dao.TransactionManager;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.Optional;

// only place that reads the current date/time (checked by an ArchUnit test)
// today() = business date, now() = business date + wall clock time, systemNow() = real time
public class BusinessClock {
    public static final String BUSINESS_DATE_KEY = "BUSINESS_DATE";
    private static final long CACHE_NANOS = 2_000_000_000L;

    private final Clock clock;
    private final TransactionManager tx;
    private final SystemParameterDao params;
    private volatile Cached cached;

    private record Cached(Optional<LocalDate> override, long loadedAtNanos) {
    }

    public BusinessClock(Clock clock, TransactionManager tx, SystemParameterDao params) {
        this.clock = clock;
        this.tx = tx;
        this.params = params;
    }

    public static Clock systemClock(ZoneId zone) {
        return Clock.system(zone);
    }

    public ZoneId zone() {
        return clock.getZone();
    }

    public Clock clock() {
        return clock;
    }

    public LocalDate today() {
        return override().orElseGet(this::systemToday);
    }

    public LocalDateTime now() {
        return LocalDateTime.of(today(), LocalTime.now(clock)).truncatedTo(ChronoUnit.MILLIS);
    }

    public LocalDate systemToday() {
        return LocalDate.now(clock);
    }

    public LocalDateTime systemNow() {
        return LocalDateTime.now(clock).truncatedTo(ChronoUnit.MILLIS);
    }

    public boolean isOverridden() {
        return override().isPresent();
    }

    public Optional<LocalDate> override() {
        Cached c = cached;
        if (c == null || System.nanoTime() - c.loadedAtNanos() > CACHE_NANOS) {
            Optional<LocalDate> loaded = tx.read(conn -> params.get(conn, BUSINESS_DATE_KEY)
                    .filter(v -> !v.isBlank()).map(LocalDate::parse));
            c = new Cached(loaded, System.nanoTime());
            cached = c;
        }
        return c.override();
    }

    public void invalidate() {
        cached = null;
    }
}
