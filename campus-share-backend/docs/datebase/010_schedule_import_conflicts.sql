-- XIA-31: persisted confirmation and cancellation provenance. Apply after 009.
USE campusshare;

ALTER TABLE schedule_import_batch
    ADD COLUMN client_request_id VARCHAR(100) NULL,
    ADD COLUMN request_hash CHAR(64) NULL,
    ADD COLUMN result_json LONGTEXT NULL,
    ADD CONSTRAINT uq_import_batch_request UNIQUE (operator_id, client_request_id);

ALTER TABLE reservation_event
    ADD COLUMN detail_json LONGTEXT NULL COMMENT '课程冲突取消的时段及导入来源快照';
