package org.campus.campussharebackend.schedule.importer.vo;

import java.util.List;

/**
 * 确认导入结果。
 *
 * @param batchId 导入批次编号，可追溯文件、学期配置与实际写入占用
 * @param successCount 成功写入条数
 * @param errorCount 校验失败条数
 * @param pendingCount 冲突待处理条数
 * @param written 成功写入的教学占用
 * @param errors 本次未能写入的条目及原因
 */
public record ImportConfirmResultVO(
        String batchId,
        int successCount,
        int errorCount,
        int pendingCount,
        List<ImportWrittenVO> written,
        List<ImportItemVO> errors) {

    public record ImportWrittenVO(String scheduleId, String resourceId, String resourceName,
                                  String startAt, String endAt, String note) {
    }
}
