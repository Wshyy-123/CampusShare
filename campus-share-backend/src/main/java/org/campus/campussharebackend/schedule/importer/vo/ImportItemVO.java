package org.campus.campussharebackend.schedule.importer.vo;

/**
 * 单行导入校验/展开结果。
 *
 * @param rowNumber 源文件行号
 * @param resourceId 资源编号
 * @param resourceName 资源名称
 * @param startAt 展开后的开始时刻（ISO 偏移时间）
 * @param endAt 展开后的结束时刻
 * @param status READY 可导入；ERROR 格式/资源/时段错误；PENDING 存在冲突需人工处理
 * @param reason 错误或冲突原因
 * @param expandedFrom 周期展开来源说明（周次、星期、节次），日期类型为空
 */
public record ImportItemVO(
        int rowNumber,
        String resourceId,
        String resourceName,
        String startAt,
        String endAt,
        String status,
        String reason,
        String expandedFrom) {

    public static ImportItemVO error(int rowNumber, String reason) {
        return new ImportItemVO(rowNumber, "", "", null, null, "ERROR", reason, null);
    }
}
