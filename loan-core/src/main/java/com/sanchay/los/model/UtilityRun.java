package com.sanchay.los.model;

import java.time.LocalDateTime;

public record UtilityRun(
        long runId,
        UtilityName utilityName,
        TriggerType triggerType,
        LocalDateTime startedAt,
        LocalDateTime completedAt,
        RunResult result,
        int applicationsProcessed,
        int alertsCreated,
        String filePath,
        String errorMessage,
        String triggeredBy) {
}
