package com.sanchay.los.model;

import java.math.BigDecimal;
import java.time.LocalDateTime;

public record Disbursement(
        long disbursementId,
        long applicationId,
        String reference,
        BigDecimal amount,
        String branchCode,
        LocalDateTime disbursedAt,
        String disbursedBy,
        String idempotencyKey) {
}
