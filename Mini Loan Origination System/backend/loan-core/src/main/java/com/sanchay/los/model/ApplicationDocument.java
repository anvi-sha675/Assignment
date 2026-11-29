package com.sanchay.los.model;

import java.time.LocalDateTime;

public record ApplicationDocument(
        long documentId,
        long applicationId,
        String docType,
        String fileName,
        String storagePath,
        String contentType,
        long sizeBytes,
        String sha256,
        LocalDateTime createdAt,
        String createdBy) {
}
