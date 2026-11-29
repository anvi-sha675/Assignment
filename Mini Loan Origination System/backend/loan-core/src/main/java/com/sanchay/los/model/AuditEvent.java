package com.sanchay.los.model;

import java.time.LocalDate;
import java.time.LocalDateTime;

/** Security audit entry (logins, config changes, exports). occurredAt is real wall-clock IST time. */
public record AuditEvent(
        long auditId,
        String eventType,
        String userCode,
        LocalDateTime occurredAt,
        LocalDate businessDate,
        String ipAddress,
        String userAgent,
        String target,
        String details,
        String outcome) {
}
