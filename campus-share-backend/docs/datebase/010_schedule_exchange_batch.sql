-- 010：课表数据交换批次幂等表（XIA-40）。
USE campusshare;

CREATE TABLE IF NOT EXISTS schedule_exchange_batch (
    batch_id VARCHAR(64) NOT NULL PRIMARY KEY,
    request_hash VARCHAR(64) NOT NULL,
    item_count INT NOT NULL,
    created_at DATETIME(3) NOT NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='课表数据交换幂等批次';
