package org.campus.campussharebackend.export;

import org.campus.campussharebackend.common.BusinessException;

/**
 * 导出文件格式（XIA-38）。仅支持 Excel（.xlsx）与 CSV。
 */
public enum ExportFormat {

    XLSX("xlsx", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"),
    CSV("csv", "text/csv; charset=UTF-8");

    private final String extension;
    private final String contentType;

    ExportFormat(String extension, String contentType) {
        this.extension = extension;
        this.contentType = contentType;
    }

    public String extension() {
        return extension;
    }

    public String contentType() {
        return contentType;
    }

    public static ExportFormat parse(String raw) {
        if (raw == null || raw.isBlank()) {
            return XLSX;
        }
        try {
            return valueOf(raw.trim().toUpperCase());
        } catch (IllegalArgumentException exception) {
            throw new BusinessException(400, "INVALID_ARGUMENT", "导出格式只支持 xlsx 或 csv");
        }
    }
}
