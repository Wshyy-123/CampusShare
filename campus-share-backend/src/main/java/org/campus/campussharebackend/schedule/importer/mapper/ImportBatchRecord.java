package org.campus.campussharebackend.schedule.importer.mapper;

import java.time.LocalDateTime;
import lombok.Data;

/**
 * 课表导入批次。记录文件、学期配置快照、操作人与写入统计，供教学占用溯源。
 */
@Data
public class ImportBatchRecord {

    private Long id;
    private String importType;
    private String fileName;
    private String configJson;
    private Long operatorId;
    private String operatorName;
    private String status;
    private Integer successCount;
    private Integer errorCount;
    private Integer pendingCount;
    private LocalDateTime createdAt;
    private LocalDateTime confirmedAt;
    private String clientRequestId;
    private String requestHash;
    private String resultJson;
}
