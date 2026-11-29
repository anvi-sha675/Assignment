package com.sanchay.los.model.exception;

import com.sanchay.los.model.ApplicationStatus;

import java.util.LinkedHashMap;
import java.util.Map;

/** A status change the state machine does not allow (HTTP 409). */
public class InvalidStateTransitionException extends LosException {
    private final ApplicationStatus from;
    private final ApplicationStatus to;

    public InvalidStateTransitionException(ApplicationStatus from, ApplicationStatus to, String message) {
        super("INVALID_STATE_TRANSITION", message, details(from, to), null);
        this.from = from;
        this.to = to;
    }

    /** For actions that are not a transition at all (e.g. editing outside DRAFT). */
    public InvalidStateTransitionException(ApplicationStatus current, String message) {
        this(current, null, message);
    }

    private static Map<String, Object> details(ApplicationStatus from, ApplicationStatus to) {
        Map<String, Object> d = new LinkedHashMap<>();
        if (from != null) d.put("currentStatus", from.name());
        if (to != null) d.put("requestedStatus", to.name());
        return d;
    }

    public ApplicationStatus from() {
        return from;
    }

    public ApplicationStatus to() {
        return to;
    }
}
