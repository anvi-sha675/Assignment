package com.sanchay.los.service;

import com.sanchay.los.dao.HistoryDao;
import com.sanchay.los.dao.LoanApplicationDao;
import com.sanchay.los.dao.TransactionManager;
import com.sanchay.los.model.ApplicationStatus;
import com.sanchay.los.model.HistoryAction;
import com.sanchay.los.model.LoanApplication;
import com.sanchay.los.model.RejectionStage;
import com.sanchay.los.model.RequestContext;
import com.sanchay.los.model.Role;
import com.sanchay.los.model.exception.ConcurrencyException;
import com.sanchay.los.model.exception.NotFoundException;
import com.sanchay.los.model.exception.ValidationException;
import com.sanchay.los.utility.IndianCurrencyFormatter;

import java.time.LocalDateTime;

/**
 * Reviewer decision on an UNDER_REVIEW application. Approval keeps the requested amount and tenure
 * exactly (approved_amount = requested_amount). Rejection requires a reason of at least 10 characters.
 */
public class ReviewService {
    public static final int MIN_REASON = 10;
    public static final int MAX_REASON = 500;

    private final TransactionManager tx;
    private final LoanApplicationDao applications;
    private final HistoryDao history;
    private final BusinessClock clock;

    public ReviewService(TransactionManager tx, LoanApplicationDao applications, HistoryDao history, BusinessClock clock) {
        this.tx = tx;
        this.applications = applications;
        this.history = history;
        this.clock = clock;
    }

    public LoanApplication approve(long applicationId, String remarks, RequestContext ctx) {
        Access.requireAny(ctx, Role.REVIEWER);
        String note = optionalRemarks(remarks);
        return tx.inTransaction(t -> {
            LoanApplication a = lock(t.connection(), applicationId);
            a.getStatus().assertTransition(ApplicationStatus.APPROVED, ctx.userCode());
            Access.requireNotMaker(ctx, a, "review");
            LocalDateTime now = clock.now();
            int rows = applications.updateReviewDecision(t.connection(), a.getApplicationId(), ApplicationStatus.APPROVED,
                    ctx.userCode(), note, a.getRequestedAmount(), null, now, a.getVersion());
            requireOne(rows, a);
            history.insert(t.connection(), a.getApplicationId(), HistoryAction.REVIEW_APPROVE, ApplicationStatus.UNDER_REVIEW,
                    ApplicationStatus.APPROVED, ctx.userCode(), now, "Approved for "
                            + IndianCurrencyFormatter.rupees(a.getRequestedAmount()) + " over " + a.getTenureMonths()
                            + " months; moved to CREDIT APPROVAL" + (note == null ? "" : ". Remarks: " + note));
            return applications.findById(t.connection(), a.getApplicationId()).orElseThrow();
        });
    }

    public LoanApplication reject(long applicationId, String reason, RequestContext ctx) {
        Access.requireAny(ctx, Role.REVIEWER);
        String r = requireReason(reason);
        return tx.inTransaction(t -> {
            LoanApplication a = lock(t.connection(), applicationId);
            a.getStatus().assertTransition(ApplicationStatus.REJECTED, ctx.userCode());
            if (a.getStatus() != ApplicationStatus.UNDER_REVIEW) {
                throw new com.sanchay.los.model.exception.InvalidStateTransitionException(a.getStatus(),
                        ApplicationStatus.REJECTED, "Reviewer rejection is only possible for UNDER_REVIEW applications; "
                        + a.getApplicationNumber() + " is " + a.getStatus());
            }
            Access.requireNotMaker(ctx, a, "review");
            LocalDateTime now = clock.now();
            int rows = applications.updateReviewDecision(t.connection(), a.getApplicationId(), ApplicationStatus.REJECTED,
                    ctx.userCode(), r, null, RejectionStage.UNDER_REVIEW, now, a.getVersion());
            requireOne(rows, a);
            history.insert(t.connection(), a.getApplicationId(), HistoryAction.REVIEW_REJECT, ApplicationStatus.UNDER_REVIEW,
                    ApplicationStatus.REJECTED, ctx.userCode(), now, "Rejected by reviewer: " + r);
            return applications.findById(t.connection(), a.getApplicationId()).orElseThrow();
        });
    }

    /** Trimmed reason of 10 to 500 characters, else a 400 validation error (status unchanged). */
    public static String requireReason(String reason) {
        String r = reason == null ? "" : reason.trim().replaceAll("\\s+", " ");
        if (r.length() < MIN_REASON) {
            throw ValidationException.field("reason", "A rejection reason of at least " + MIN_REASON
                    + " characters is required (got " + r.length() + ")");
        }
        if (r.length() > MAX_REASON) {
            throw ValidationException.field("reason", "The reason can be at most " + MAX_REASON + " characters");
        }
        return r;
    }

    static String optionalRemarks(String remarks) {
        if (remarks == null || remarks.isBlank()) {
            return null;
        }
        String r = remarks.trim().replaceAll("\\s+", " ");
        if (r.length() > MAX_REASON) {
            throw ValidationException.field("remarks", "Remarks can be at most " + MAX_REASON + " characters");
        }
        return r;
    }

    private LoanApplication lock(java.sql.Connection c, long id) throws java.sql.SQLException {
        return applications.findByIdForUpdate(c, id).orElseThrow(() -> new NotFoundException("Application " + id + " not found"));
    }

    static void requireOne(int rows, LoanApplication a) {
        if (rows == 0) {
            throw new ConcurrencyException("Application " + a.getApplicationNumber()
                    + " was changed by someone else. Reload and try again.");
        }
    }
}
