-- MySQL 5.7.26 classroom approval examples for manual testing.
-- Import only into a NEW database after the initialization scripts in README.md,
-- including 017_classroom_approval.sql and 018_classroom_application_reason.sql.
-- All rows use the four fictional demo accounts from 002_demo_data.sql.
USE campusshare;

SET @demo_day = DATE_ADD(CURRENT_DATE, INTERVAL 1 DAY);
SET @demo_start = TIMESTAMP(@demo_day, '09:00:00');
SET @demo_end = TIMESTAMP(@demo_day, '10:00:00');
SET @seed_now = NOW(3);

START TRANSACTION;

INSERT INTO reservation (
    id, user_id, resource_id, client_request_id, accepted_at, arrival_deadline,
    start_at, end_at, status, cancel_reason, review_reason, application_reason,
    created_at, updated_at
) VALUES
    (9001, 1, 501, 'manual-classroom-pending-9001', @seed_now,
     DATE_ADD(@demo_start, INTERVAL 15 MINUTE), @demo_start, @demo_end,
     'PENDING_APPROVAL', NULL, NULL,
     '软件工程课程小组讨论，整理项目展示内容。', @seed_now, @seed_now),
    (9002, 2, 505, 'manual-classroom-rejected-9002', DATE_SUB(@seed_now, INTERVAL 60 MINUTE),
     DATE_ADD(@demo_start, INTERVAL 15 MINUTE), @demo_start, @demo_end,
     'CANCELLED', 'APPROVAL_REJECTED',
     '该教室时段需要安排课程活动，请选择其他时间。',
     '准备课程展示资料并进行小组讨论。',
     DATE_SUB(@seed_now, INTERVAL 60 MINUTE), DATE_SUB(@seed_now, INTERVAL 50 MINUTE)),
    (9003, 3, 506, 'manual-classroom-approved-9003', DATE_SUB(@seed_now, INTERVAL 120 MINUTE),
     DATE_ADD(@demo_start, INTERVAL 15 MINUTE), @demo_start, @demo_end,
     'RESERVED', NULL, NULL,
     '教师课程答疑与学生项目评审。',
     DATE_SUB(@seed_now, INTERVAL 120 MINUTE), DATE_SUB(@seed_now, INTERVAL 110 MINUTE));

INSERT INTO reservation_event (
    reservation_id, event_type, operator_id, occurred_at, request_id, reason
) VALUES
    (9001, 'CREATED', 1, @seed_now, 'manual-seed-classroom-9001', '创建教室预约'),
    (9002, 'CREATED', 2, DATE_SUB(@seed_now, INTERVAL 60 MINUTE), 'manual-seed-classroom-9002', '创建教室预约'),
    (9002, 'CANCELLED', 4, DATE_SUB(@seed_now, INTERVAL 50 MINUTE), 'manual-seed-classroom-9002', 'APPROVAL_REJECTED'),
    (9003, 'CREATED', 3, DATE_SUB(@seed_now, INTERVAL 120 MINUTE), 'manual-seed-classroom-9003', '创建教室预约'),
    (9003, 'APPROVED', 4, DATE_SUB(@seed_now, INTERVAL 110 MINUTE), 'manual-seed-classroom-9003', 'CLASSROOM_APPROVED');

COMMIT;

SELECT id, user_id, resource_id, status, application_reason, review_reason
FROM reservation
WHERE id IN (9001, 9002, 9003)
ORDER BY id;
