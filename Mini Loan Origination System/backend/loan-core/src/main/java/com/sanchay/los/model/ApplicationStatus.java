package com.sanchay.los.model;

import com.sanchay.los.model.exception.InvalidStateTransitionException;

import java.util.Collections;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

/**
 * Loan application lifecycle. The transition table below is the single source of truth:
 * every status change in the system goes through {@link #assertTransition}.
 *
 * <pre>
 * DRAFT             -> UNDER_REVIEW, REJECTED   (on submission only)
 * UNDER_REVIEW      -> APPROVED, REJECTED       (reviewer decision)
 * APPROVED          -> DISBURSED, REJECTED      (disbursement / credit-approval rejection)
 * DISBURSED         -> CORE_BANKING_PUSH        (SYSTEM actor only)
 * CORE_BANKING_PUSH -> EXIT                     (SYSTEM actor only)
 * REJECTED, EXIT    -> (terminal)
 * </pre>
 */
public enum ApplicationStatus {
    DRAFT("Draft"),
    UNDER_REVIEW("Under Review"),
    APPROVED("Credit Approval"),
    REJECTED("Rejected"),
    DISBURSED("Disbursed"),
    CORE_BANKING_PUSH("Core Banking Push"),
    EXIT("Exit");

    /** Actor code used by the CoreDataPush utility; the only actor allowed to drive system stages. */
    public static final String SYSTEM_CORE_PUSH_ACTOR = "SYSTEM:CORE_DATA_PUSH";

    private static final Map<ApplicationStatus, Set<ApplicationStatus>> TRANSITIONS;
    private static final Set<ApplicationStatus> SYSTEM_ONLY_TARGETS = EnumSet.of(CORE_BANKING_PUSH, EXIT);
    private static final Set<ApplicationStatus> ACTIVE = EnumSet.of(DRAFT, UNDER_REVIEW, APPROVED);

    static {
        EnumMap<ApplicationStatus, Set<ApplicationStatus>> t = new EnumMap<>(ApplicationStatus.class);
        t.put(DRAFT, EnumSet.of(UNDER_REVIEW, REJECTED));
        t.put(UNDER_REVIEW, EnumSet.of(APPROVED, REJECTED));
        t.put(APPROVED, EnumSet.of(DISBURSED, REJECTED));
        t.put(DISBURSED, EnumSet.of(CORE_BANKING_PUSH));
        t.put(CORE_BANKING_PUSH, EnumSet.of(EXIT));
        t.put(REJECTED, EnumSet.noneOf(ApplicationStatus.class));
        t.put(EXIT, EnumSet.noneOf(ApplicationStatus.class));
        t.replaceAll((k, v) -> Collections.unmodifiableSet(v));
        TRANSITIONS = Collections.unmodifiableMap(t);
    }

    private final String label;

    ApplicationStatus(String label) {
        this.label = label;
    }

    /** UI label (APPROVED is shown as "Credit Approval", the stage it represents). */
    public String label() {
        return label;
    }

    public Set<ApplicationStatus> allowedTargets() {
        return TRANSITIONS.get(this);
    }

    public boolean canTransitionTo(ApplicationStatus target) {
        return TRANSITIONS.get(this).contains(target);
    }

    public boolean isTerminal() {
        return TRANSITIONS.get(this).isEmpty();
    }

    public boolean isActive() {
        return ACTIVE.contains(this);
    }

    public static Set<ApplicationStatus> activeStatuses() {
        return Collections.unmodifiableSet(ACTIVE);
    }

    /** Statuses reached once money has moved (DISBURSED or later). */
    public boolean isDisbursedOrLater() {
        return this == DISBURSED || this == CORE_BANKING_PUSH || this == EXIT;
    }

    /**
     * Validates a transition for the given actor.
     *
     * @throws InvalidStateTransitionException if the table does not allow it, or a human actor
     *                                         tries to drive a system-only stage
     */
    public void assertTransition(ApplicationStatus target, String actor) {
        if (!canTransitionTo(target)) {
            throw new InvalidStateTransitionException(this, target,
                    "Transition " + this + " -> " + target + " is not allowed"
                            + (isTerminal() ? " (" + this + " is a terminal status)" : "")
                            + ". Allowed from " + this + ": " + (allowedTargets().isEmpty() ? "none" : allowedTargets()));
        }
        if (SYSTEM_ONLY_TARGETS.contains(target) && !SYSTEM_CORE_PUSH_ACTOR.equals(actor)) {
            throw new InvalidStateTransitionException(this, target,
                    "Transition " + this + " -> " + target + " is system-driven and can only be performed by "
                            + SYSTEM_CORE_PUSH_ACTOR);
        }
    }
}
