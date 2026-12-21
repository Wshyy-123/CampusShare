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
