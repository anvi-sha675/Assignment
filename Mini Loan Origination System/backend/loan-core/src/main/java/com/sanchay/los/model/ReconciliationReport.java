package com.sanchay.los.model;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/**
 * Disbursed vs pushed reconciliation.
 * <ul>
 *   <li>{@code missing}: applications at EXIT with no NG_CORE_BANKING row. Must be 0.</li>
 *   <li>{@code duplicates}: applications with more than one core row. Must be 0 (UNIQUE constraint).</li>
 *   <li>{@code pendingPush}: DISBURSED / CORE_BANKING_PUSH applications not yet in core (in flight).</li>
 *   <li>{@code amountMismatches}: approved vs disbursed vs core amounts differ. Must be 0.</li>
 * </ul>
 */
public record ReconciliationReport(
        long disbursedOrLater,
        long coreRows,
        long pushedAndExited,
        long pendingPush,
        long missing,
        long duplicates,
        long amountMismatches,
        BigDecimal disbursedTotal,
        BigDecimal coreTotal,
        List<StuckItem> stuck,
        List<MissingItem> missingItems,
        List<MismatchItem> mismatchItems) {

    public ReconciliationReport {
        stuck = List.copyOf(stuck);
        missingItems = List.copyOf(missingItems);
        mismatchItems = List.copyOf(mismatchItems);
    }

    public boolean healthy() {
        return missing == 0 && duplicates == 0 && amountMismatches == 0;
    }

    public record StuckItem(long applicationId, String applicationNumber, String status, int attempts,
                            String lastError, LocalDateTime nextAttemptAt) {
    }

    public record MissingItem(long applicationId, String applicationNumber, String status) {
    }

    public record MismatchItem(long applicationId, String applicationNumber, BigDecimal approvedAmount,
                               BigDecimal disbursedAmount, BigDecimal coreApproved, BigDecimal coreDisbursed) {
    }
}
