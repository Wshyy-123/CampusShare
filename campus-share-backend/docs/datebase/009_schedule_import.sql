-- ============================================================
-- 校享 CampusShare 迁移 009：课表批量导入批次溯源
-- 适用：已应用 001 至 008 的 campusshare 数据库。不重写已有脚本。
-- S2-03/XIA-23 按日期批量导入、S2-04/XIA-27 按教学周批量导入。
-- 1) resource_block 增加来源批次列，便于追溯生效占用来自哪次导入；
-- 2) 新增导入批次表，记录文件、学期配置快照、操作人与写入统计。
-- 列/表判断后再创建，可重复执行，不影响既有 001-008 历史数据。
-- ============================================================

USE campusshare;

SET @sql = (SELECT IF(COUNT(*) = 0,
    'ALTER TABLE resource_block ADD COLUMN source_batch_id BIGINT NULL AFTER reason',
    'SELECT 1')
    FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'resource_block' AND COLUMN_NAME = 'source_batch_id');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

CREATE TABLE IF NOT EXISTS schedule_import_batch (
    id BIGINT NOT NULL AUTO_INCREMENT,
    import_type VARCHAR(16) NOT NULL COMMENT 'DATE 按日期 / WEEKLY 按教学周',
    file_name VARCHAR(255) NOT NULL COMMENT '源文件名',
    config_json LONGTEXT NULL COMMENT '学期配置快照（首周起始日、节次表等）',
    operator_id BIGINT NOT NULL COMMENT '操作管理员',
    operator_name VARCHAR(50) NULL COMMENT '操作管理员显示名',
    status VARCHAR(16) NOT NULL DEFAULT 'CONFIRMED',
    success_count INT NOT NULL DEFAULT 0,
    error_count INT NOT NULL DEFAULT 0,
    pending_count INT NOT NULL DEFAULT 0,
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    confirmed_at DATETIME(3) NULL,
    PRIMARY KEY (id),
    KEY ix_import_batch_operator (operator_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='课表导入批次';
