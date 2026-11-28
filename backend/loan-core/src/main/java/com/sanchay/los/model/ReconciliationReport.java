package com.sanchay.los.model;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

// missing, duplicates and amountMismatches should all be 0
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
