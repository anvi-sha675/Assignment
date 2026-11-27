package com.sanchay.los.model;

import java.time.LocalDate;
import java.time.LocalDateTime;

public record SystemAlert(
        long alertId,
        long applicationId,
        String applicationNumber,
        String customerName,
        AlertType alertType,
        LocalDate alertDate,
        String details,
        LocalDateTime createdAt,
        String acknowledgedBy,
        LocalDateTime acknowledgedAt) {
}
