package com.sanchay.los.service;

import com.sanchay.los.dao.AuditDao;
import com.sanchay.los.dao.TransactionManager;
import com.sanchay.los.model.AuditEvent;
import com.sanchay.los.model.PageResult;
import com.sanchay.los.model.RequestContext;
import com.sanchay.los.model.Role;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.sql.Connection;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.List;

/**
 * Security audit log. Events are written either in their own transaction (logins, exports, so they
 * survive a failed operation) or inside the caller's transaction (config changes, so they are atomic).
 */
public class AuditService {
    private static final Logger log = LoggerFactory.getLogger(AuditService.class);

    public static final String LOGIN_SUCCESS = "LOGIN_SUCCESS";
    public static final String LOGIN_FAILURE = "LOGIN_FAILURE";
    public static final String ACCOUNT_LOCKED = "ACCOUNT_LOCKED";
    public static final String LOGOUT = "LOGOUT";
    public static final String PASSWORD_CHANGE = "PASSWORD_CHANGE";
    public static final String CONFIG_CHANGE = "CONFIG_CHANGE";
    public static final String BUSINESS_DATE_CHANGE = "BUSINESS_DATE_CHANGE";
    public static final String SCHEDULE_CHANGE = "SCHEDULE_CHANGE";
    public static final String USER_CHANGE = "USER_CHANGE";
    public static final String REPORT_EXPORT = "REPORT_EXPORT";
    public static final String KYC_REVEAL = "KYC_REVEAL";
    public static final String FAULT_INJECTION = "FAULT_INJECTION";
    public static final String UTILITY_MANUAL_RUN = "UTILITY_MANUAL_RUN";
    public static final String FILE_DOWNLOAD = "FILE_DOWNLOAD";
    public static final String VERIFICATION_RUN = "VERIFICATION_RUN";

    private final TransactionManager tx;
    private final AuditDao dao;
    private final BusinessClock clock;

    public AuditService(TransactionManager tx, AuditDao dao, BusinessClock clock) {
        this.tx = tx;
        this.dao = dao;
        this.clock = clock;
    }

    /** Own transaction. Never throws: a failing audit write is logged, not propagated. */
    public void record(String type, RequestContext ctx, String target, String details, boolean success) {
        try {
            tx.run(t -> {
                recordInTx(t.connection(), type, ctx, target, details, success);
                return null;
            });
        } catch (RuntimeException e) {
            log.error("Could not write audit event {} for {}", type, ctx == null ? null : ctx.userCode(), e);
        }
    }

    /** Inside the caller's transaction (rolls back together with the change it describes). */
    public void recordInTx(Connection c, String type, RequestContext ctx, String target, String details, boolean success)
            throws SQLException {
        dao.insert(c, type, ctx == null ? null : ctx.userCode(), clock.systemNow(), clock.today(),
                ctx == null ? null : ctx.ipAddress(), ctx == null ? null : ctx.userAgent(), target, details, success);
    }

    public PageResult<AuditEvent> search(RequestContext ctx, String type, String user, LocalDate from, LocalDate to,
                                         int page, int size) {
        Access.requireAny(ctx, Role.ADMIN, Role.AUDITOR);
        return tx.read(c -> dao.search(c, type, user, from, to, page, size));
    }

    public List<String> eventTypes(RequestContext ctx) {
        Access.requireAny(ctx, Role.ADMIN, Role.AUDITOR);
        return tx.read(dao::eventTypes);
    }
}
