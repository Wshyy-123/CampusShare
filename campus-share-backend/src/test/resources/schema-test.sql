DROP TABLE IF EXISTS library_attendee;
DROP TABLE IF EXISTS library_application;
DROP TABLE IF EXISTS credit_appeal;
DROP TABLE IF EXISTS resource_favorite;
-- 隔离测试夹具：H2(MySQL 模式) 与 MySQL 5.7.26 均可执行。
-- 不创建/切换数据库，避免影响共享库；测试库由 CI 或本地环境准备。
DROP TABLE IF EXISTS schedule_exchange_batch;
DROP TABLE IF EXISTS resource_schedule_event;
DROP TABLE IF EXISTS violation_record;
DROP TABLE IF EXISTS reservation_event;
DROP TABLE IF EXISTS reservation;
DROP TABLE IF EXISTS resource_block;
DROP TABLE IF EXISTS resource_opening;
DROP TABLE IF EXISTS resource;
DROP TABLE IF EXISTS resource_catalog_guard;
DROP TABLE IF EXISTS app_user;
DROP TABLE IF EXISTS schedule_import_batch;

CREATE TABLE app_user (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    account VARCHAR(50) NOT NULL UNIQUE,
    password_hash VARCHAR(100) NOT NULL,
    display_name VARCHAR(50) NOT NULL,
    role VARCHAR(32) NOT NULL,
    enabled BOOLEAN NOT NULL DEFAULT TRUE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE resource (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    name VARCHAR(100) NOT NULL,
    location VARCHAR(100) NOT NULL,
    resource_type VARCHAR(32) NOT NULL,
    unit_label VARCHAR(50) NOT NULL,
    enabled BOOLEAN NOT NULL DEFAULT TRUE,
    building VARCHAR(50) NULL,
    area VARCHAR(50) NULL,
    floor INT NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE schedule_exchange_batch (
    batch_id VARCHAR(64) NOT NULL PRIMARY KEY,
    request_hash VARCHAR(64) NOT NULL,
    item_count INT NOT NULL,
    created_at DATETIME(3) NOT NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE resource_catalog_guard (id INT NOT NULL PRIMARY KEY) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
INSERT INTO resource_catalog_guard(id) VALUES (1);

CREATE TABLE resource_opening (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    resource_id BIGINT NOT NULL,
    start_at DATETIME(3) NOT NULL,
    end_at DATETIME(3) NOT NULL,
    note VARCHAR(200) NULL,
    CONSTRAINT fk_test_opening_resource FOREIGN KEY (resource_id) REFERENCES resource (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE resource_block (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    resource_id BIGINT NOT NULL,
    block_type VARCHAR(32) NOT NULL,
    start_at DATETIME(3) NOT NULL,
    end_at DATETIME(3) NOT NULL,
    reason VARCHAR(500) NOT NULL,
    source_batch_id BIGINT NULL,
    CONSTRAINT fk_test_block_resource FOREIGN KEY (resource_id) REFERENCES resource (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE INDEX ix_test_block_resource_time ON resource_block (resource_id, start_at, end_at);

CREATE TABLE reservation (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    user_id BIGINT NOT NULL,
    resource_id BIGINT NOT NULL,
    client_request_id VARCHAR(100) NOT NULL,
    start_at DATETIME(3) NOT NULL,
    end_at DATETIME(3) NOT NULL,
    accepted_at DATETIME(3) NOT NULL,
    arrival_deadline DATETIME(3) NULL,
    status VARCHAR(32) NOT NULL,
    cancel_reason VARCHAR(32),
    review_reason VARCHAR(500),
    -- H2 counts supplementary Unicode characters as two units. The service enforces 100 code points.
    application_reason VARCHAR(200),
    check_in_at DATETIME(3),
    check_out_at DATETIME(3),
    created_at DATETIME(3) NOT NULL,
    updated_at DATETIME(3) NOT NULL,
    CONSTRAINT uq_test_reservation_request UNIQUE (user_id, client_request_id),
    CONSTRAINT fk_test_reservation_user FOREIGN KEY (user_id) REFERENCES app_user (id),
    CONSTRAINT fk_test_reservation_resource FOREIGN KEY (resource_id) REFERENCES resource (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE INDEX ix_test_reservation_resource_time ON reservation (resource_id, start_at, end_at);
CREATE INDEX ix_test_reservation_user_time ON reservation (user_id, start_at);

CREATE TABLE reservation_event (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    reservation_id BIGINT NOT NULL,
    event_type VARCHAR(32) NOT NULL,
    operator_id BIGINT,
    occurred_at DATETIME(3) NOT NULL,
    request_id VARCHAR(64) NOT NULL,
    reason VARCHAR(500) NOT NULL,
    detail_json LONGTEXT NULL,
    CONSTRAINT fk_test_event_reservation FOREIGN KEY (reservation_id) REFERENCES reservation (id),
    CONSTRAINT fk_test_event_operator FOREIGN KEY (operator_id) REFERENCES app_user (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE violation_record (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    reservation_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    violation_type VARCHAR(32) NOT NULL,
    occurred_at DATETIME(3) NOT NULL,
    CONSTRAINT uq_test_violation UNIQUE (reservation_id, violation_type),
    CONSTRAINT fk_test_violation_reservation FOREIGN KEY (reservation_id) REFERENCES reservation (id),
    CONSTRAINT fk_test_violation_user FOREIGN KEY (user_id) REFERENCES app_user (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE resource_schedule_event (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    resource_id BIGINT NOT NULL,
    schedule_type VARCHAR(16) NOT NULL,
    schedule_id BIGINT NOT NULL,
    operation VARCHAR(16) NOT NULL,
    operator_id BIGINT NOT NULL,
    occurred_at DATETIME(3) NOT NULL,
    request_id VARCHAR(64) NOT NULL,
    before_json LONGTEXT NULL,
    after_json LONGTEXT NULL,
    CONSTRAINT fk_schedule_event_resource FOREIGN KEY(resource_id) REFERENCES resource(id),
    CONSTRAINT fk_schedule_event_operator FOREIGN KEY(operator_id) REFERENCES app_user(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE schedule_import_batch (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    import_type VARCHAR(16) NOT NULL,
    file_name VARCHAR(255) NOT NULL,
    config_json LONGTEXT NULL,
    operator_id BIGINT NOT NULL,
    operator_name VARCHAR(50) NULL,
    status VARCHAR(16) NOT NULL DEFAULT 'CONFIRMED',
    success_count INT NOT NULL DEFAULT 0,
    error_count INT NOT NULL DEFAULT 0,
    pending_count INT NOT NULL DEFAULT 0,
    created_at DATETIME(3) NOT NULL,
    confirmed_at DATETIME(3) NULL,
    client_request_id VARCHAR(100) NULL,
    request_hash CHAR(64) NULL,
    result_json LONGTEXT NULL,
    CONSTRAINT uq_test_import_batch_request UNIQUE (operator_id, client_request_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS resource_favorite (
    user_id BIGINT NOT NULL,
    resource_id BIGINT NOT NULL,
    saved_at DATETIME(3) NOT NULL,
    PRIMARY KEY (user_id,resource_id),
    FOREIGN KEY (user_id) REFERENCES app_user(id),
    FOREIGN KEY (resource_id) REFERENCES resource(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS credit_appeal (
    violation_id BIGINT PRIMARY KEY,
    explanation VARCHAR(500) NOT NULL,
    submitted_at DATETIME(3) NOT NULL,
    decision VARCHAR(16) NOT NULL DEFAULT 'PENDING',
    reviewer_id BIGINT,
    response VARCHAR(500),
    reviewed_at DATETIME(3),
    FOREIGN KEY (violation_id) REFERENCES violation_record(id),
    FOREIGN KEY (reviewer_id) REFERENCES app_user(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS library_application (
 reservation_id BIGINT PRIMARY KEY,
 required_count INT NOT NULL,
 review_state VARCHAR(16) NOT NULL,
 proof MEDIUMBLOB,
 reviewer BIGINT,
 review_note VARCHAR(300),
 reviewed_at DATETIME(3),
 FOREIGN KEY (reservation_id) REFERENCES reservation(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
CREATE TABLE IF NOT EXISTS library_attendee (
 reservation_id BIGINT NOT NULL,
 user_id BIGINT NOT NULL,
 arrived_at DATETIME(3),
 PRIMARY KEY (reservation_id,user_id),
 FOREIGN KEY (reservation_id) REFERENCES library_application(reservation_id),
 FOREIGN KEY (user_id) REFERENCES app_user(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
