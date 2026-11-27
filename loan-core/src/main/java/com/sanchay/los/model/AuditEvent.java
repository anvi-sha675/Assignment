package com.sanchay.los.model;

import java.time.LocalDate;
import java.time.LocalDateTime;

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
