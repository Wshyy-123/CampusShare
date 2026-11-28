package org.campus.campussharebackend.schedule.importer.vo;

public record ImportBatchVO(
        String id, String importType, String fileName, String configJson, String operatorId, String operatorName,
        String status, int successCount, int errorCount, int pendingCount, String createdAt, String confirmedAt,
        ImportConfirmResultVO result) {}
