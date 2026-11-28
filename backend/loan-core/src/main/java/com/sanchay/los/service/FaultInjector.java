package com.sanchay.los.service;

import com.sanchay.los.model.exception.BusinessRuleException;
import com.sanchay.los.model.exception.FaultInjectedException;

import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

// demo only: makes the next disbursement/submission fail before commit to prove rollback
public class FaultInjector {
    public enum Point { DISBURSEMENT, SUBMISSION, CORE_PUSH }

    private final boolean enabled;
    private final AtomicReference<Point> armed = new AtomicReference<>();

    public FaultInjector(boolean enabled) {
        this.enabled = enabled;
    }

    public boolean enabled() {
        return enabled;
    }

    public void arm(Point point) {
        if (!enabled) {
            throw new BusinessRuleException("FAULT_INJECTION_DISABLED", "Fault injection is only available in the demo profile");
        }
        armed.set(point);
    }

    public void disarm() {
        armed.set(null);
    }

    public Optional<Point> armedPoint() {
        return Optional.ofNullable(armed.get());
    }

    public void checkpoint(Point point) {
        if (enabled && armed.compareAndSet(point, null)) {
            throw new FaultInjectedException(point.name());
        }
    }
}
