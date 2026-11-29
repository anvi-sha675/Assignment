package com.sanchay.los.service;

import com.sanchay.los.dao.SystemParameterDao;
import com.sanchay.los.dao.TransactionManager;
import com.sanchay.los.model.RequestContext;
import com.sanchay.los.model.Role;
import com.sanchay.los.model.exception.ValidationException;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Business date and utility schedule settings (system_parameter). Changes are audited and
 * listeners (the utility scheduler) are told so they can re-schedule immediately.
 */
public class SystemSettingsService {
    public static final String OVERDUE_RUN_TIME = "OVERDUE_RUN_TIME";
    public static final String OVERDUE_THRESHOLD_DAYS = "OVERDUE_THRESHOLD_DAYS";
    public static final String CORE_PUSH_INTERVAL_SECONDS = "CORE_PUSH_INTERVAL_SECONDS";

    private final TransactionManager tx;
    private final SystemParameterDao dao;
    private final BusinessClock clock;
    private final AuditService audit;
    private final List<Runnable> scheduleListeners = new CopyOnWriteArrayList<>();

    public record BusinessDateInfo(LocalDate businessDate, LocalDate systemDate, boolean overridden) {
    }

    public record Schedule(LocalTime overdueRunTime, int overdueThresholdDays, int corePushIntervalSeconds) {
    }

    public SystemSettingsService(TransactionManager tx, SystemParameterDao dao, BusinessClock clock, AuditService audit) {
        this.tx = tx;
        this.dao = dao;
        this.clock = clock;
        this.audit = audit;
    }

    public void onScheduleChange(Runnable listener) {
        scheduleListeners.add(listener);
    }

    public BusinessDateInfo businessDate() {
        return new BusinessDateInfo(clock.today(), clock.systemToday(), clock.isOverridden());
    }

    public BusinessDateInfo setBusinessDate(LocalDate date, RequestContext ctx) {
        Access.requireAny(ctx, Role.ADMIN);
        if (date == null) {
            throw ValidationException.field("businessDate", "Business date is required");
        }
        if (date.isBefore(LocalDate.of(2000, 1, 1)) || date.isAfter(clock.systemToday().plusYears(5))) {
            throw ValidationException.field("businessDate", "Business date must be between 2000-01-01 and five years from today");
        }
        LocalDate before = clock.today();
        tx.run(t -> {
            dao.set(t.connection(), BusinessClock.BUSINESS_DATE_KEY, date.toString(), ctx.userCode(), clock.systemNow());
            audit.recordInTx(t.connection(), AuditService.BUSINESS_DATE_CHANGE, ctx, "BUSINESS_DATE",
                    before + " -> " + date + " (override)", true);
            return null;
        });
        clock.invalidate();
        return businessDate();
    }

    public BusinessDateInfo resetBusinessDate(RequestContext ctx) {
        Access.requireAny(ctx, Role.ADMIN);
        LocalDate before = clock.today();
        tx.run(t -> {
            dao.set(t.connection(), BusinessClock.BUSINESS_DATE_KEY, null, ctx.userCode(), clock.systemNow());
            audit.recordInTx(t.connection(), AuditService.BUSINESS_DATE_CHANGE, ctx, "BUSINESS_DATE",
                    before + " -> today (" + clock.systemToday() + "), override cleared", true);
            return null;
        });
        clock.invalidate();
        return businessDate();
    }

    public Schedule schedule() {
        return tx.read(c -> new Schedule(
                LocalTime.parse(dao.get(c, OVERDUE_RUN_TIME).orElse("09:00")),
                Integer.parseInt(dao.get(c, OVERDUE_THRESHOLD_DAYS).orElse("2")),
                Integer.parseInt(dao.get(c, CORE_PUSH_INTERVAL_SECONDS).orElse("15"))));
    }

    public int overdueThresholdDays() {
        return schedule().overdueThresholdDays();
    }

    public Schedule updateSchedule(String overdueRunTime, Integer corePushIntervalSeconds, RequestContext ctx) {
        Access.requireAny(ctx, Role.ADMIN);
        LocalTime time;
        try {
            time = LocalTime.parse(overdueRunTime == null ? "" : overdueRunTime.trim());
        } catch (DateTimeParseException e) {
            throw ValidationException.field("overdueRunTime", "Use 24-hour HH:mm, e.g. 09:00");
        }
        if (corePushIntervalSeconds == null || corePushIntervalSeconds < 5 || corePushIntervalSeconds > 3600) {
            throw ValidationException.field("corePushIntervalSeconds", "Interval must be between 5 and 3600 seconds");
        }
        Schedule before = schedule();
        tx.run(t -> {
            dao.set(t.connection(), OVERDUE_RUN_TIME, time.toString(), ctx.userCode(), clock.systemNow());
            dao.set(t.connection(), CORE_PUSH_INTERVAL_SECONDS, corePushIntervalSeconds.toString(), ctx.userCode(), clock.systemNow());
            audit.recordInTx(t.connection(), AuditService.SCHEDULE_CHANGE, ctx, "utility_schedule",
                    "overdue " + before.overdueRunTime() + " -> " + time + ", corePush " + before.corePushIntervalSeconds()
                            + "s -> " + corePushIntervalSeconds + "s", true);
            return null;
        });
        scheduleListeners.forEach(Runnable::run);
        return schedule();
    }
}
