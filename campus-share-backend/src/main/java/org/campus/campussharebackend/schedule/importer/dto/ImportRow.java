package org.campus.campussharebackend.schedule.importer.dto;

/**
 * 导入文件解析后的单行记录。DATE 类型使用 date/startTime/endTime；
 * WEEKLY 类型使用 weeks/weekday/periodStart/periodEnd。
 *
 * @param rowNumber 源文件行号（含表头起始计数，便于错误定位）
 * @param resourceId 资源编号
 * @param date 具体日期（DATE 类型，yyyy-MM-dd）
 * @param startTime 开始时间（HH:mm 或完整偏移时间）
 * @param endTime 结束时间
 * @param weeks 教学周次表达式，如 1-16、1,3,5、1-4,7（WEEKLY 类型）
 * @param weekday 星期几，1=周一 … 7=周日（WEEKLY 类型）
 * @param periodStart 起始节次号（WEEKLY 类型）
 * @param periodEnd 结束节次号（WEEKLY 类型）
 * @param note 课程/占用说明
 */
public record ImportRow(
        Integer rowNumber,
        String resourceId,
        String date,
        String startTime,
        String endTime,
        String weeks,
        Integer weekday,
        Integer periodStart,
        Integer periodEnd,
        String note) {
}
