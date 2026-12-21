package org.campus.campussharebackend.schedule.importer.vo;

import java.util.List;

public record ImportConfirmResultVO(
        String batchId, int successCount, int errorCount, int pendingCount, int duplicateCount,
        List<ImportWrittenVO> written, List<ImportItemVO> errors, List<ImportItemVO> items,
        Integer replacedCount) {

    public static ImportConfirmResultVO of(long batchId, List<ImportItemVO> items, int replacedCount) {
        var written = items.stream().filter(item -> "SUCCESS".equals(item.status())
                        && !"ALREADY_IMPORTED".equals(item.code()))
                .map(item -> new ImportWrittenVO(item.scheduleId(), item.resourceId(), item.resourceName(),
                        item.startAt(), item.endAt(), item.note())).toList();
        var errors = items.stream().filter(item -> !"SUCCESS".equals(item.status())).toList();
        int errorCount = (int) errors.stream().filter(item -> "ERROR".equals(item.status())).count();
        return new ImportConfirmResultVO(Long.toString(batchId), written.size(), errorCount,
                errors.size() - errorCount, items.size() - written.size() - errors.size(), written, errors, items,
                replacedCount);
    }

    public record ImportWrittenVO(String scheduleId, String resourceId, String resourceName,
                                  String startAt, String endAt, String note) {}
}
