package com.sanchay.los.model;

import java.time.LocalDateTime;

public record ApplicationHistory(
        long historyId,
        long applicationId,
        HistoryAction action,
        ApplicationStatus oldStatus,
        ApplicationStatus newStatus,
        String performedBy,
        LocalDateTime performedAt,
        String remarks) {
}
