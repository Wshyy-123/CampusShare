package org.campus.campussharebackend.schedule.importer.dto;

import java.util.List;

/**
 * 课表批量导入请求。前端完成文件解析（CSV/XLSX）后提交结构化行；
 * 后端统一做资源、时段、冲突校验，周期类型再按学期配置展开。
 *
 * @param importType DATE 按具体日期；WEEKLY 按教学周周期展开
 * @param fileName 源文件名，用于溯源
 * @param config 周期课表学期配置（WEEKLY 类型必填）
 * @param rows 解析后的行集合
 * @param clientRequestId 同一次确认导入的重试标识，预览不使用
 */
public record ImportPreviewRequest(String importType, String fileName, ImportConfig config,
                                   List<ImportRow> rows, String clientRequestId) {

    public boolean weekly() {
        return "WEEKLY".equalsIgnoreCase(importType);
    }
}
