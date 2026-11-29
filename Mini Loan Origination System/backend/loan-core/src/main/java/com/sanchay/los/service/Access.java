package com.sanchay.los.service;

import com.sanchay.los.model.LoanApplication;
import com.sanchay.los.model.RequestContext;
import com.sanchay.los.model.Role;
import com.sanchay.los.model.exception.AuthorizationException;

import java.util.Arrays;
import java.util.Objects;
import java.util.stream.Collectors;

/** Role and maker-checker checks. The service layer is the authority; the UI only hides buttons. */
public final class Access {

    private Access() {
    }

    public static void requireAny(RequestContext ctx, Role... roles) {
        if (ctx == null || !ctx.hasAnyRole(roles)) {
            throw new AuthorizationException("FORBIDDEN_ROLE", "This action requires the role "
                    + Arrays.stream(roles).map(Role::label).collect(Collectors.joining(" or ")));
        }
    }

    /** The maker (creator / submitter) of an application can never be its reviewer. */
    public static void requireNotMaker(RequestContext ctx, LoanApplication app, String action) {
        if (Objects.equals(ctx.userCode(), app.getCreatedBy()) || Objects.equals(ctx.userCode(), app.getSubmittedBy())) {
            throw new AuthorizationException("MAKER_CHECKER_VIOLATION", "Maker-checker: you created or submitted "
                    + app.getApplicationNumber() + ", so a different user must " + action + " it.");
        }
    }

    /** The reviewer cannot also give credit approval, and makers cannot either. */
    public static void requireNotReviewerOrMaker(RequestContext ctx, LoanApplication app, String action) {
        requireNotMaker(ctx, app, action);
        if (Objects.equals(ctx.userCode(), app.getReviewerCode())) {
            throw new AuthorizationException("MAKER_CHECKER_VIOLATION", "Maker-checker: you reviewed "
                    + app.getApplicationNumber() + ", so a different credit officer must " + action + " it.");
        }
    }

    /** Disbursement must be done by someone who did not create, review or credit-approve the loan. */
    public static void requireIndependentDisburser(RequestContext ctx, LoanApplication app) {
        requireNotReviewerOrMaker(ctx, app, "disburse");
        if (Objects.equals(ctx.userCode(), app.getCreditApprovedBy())) {
            throw new AuthorizationException("MAKER_CHECKER_VIOLATION", "Maker-checker: you gave credit approval for "
                    + app.getApplicationNumber() + ", so a different officer must disburse it.");
        }
    }
}
