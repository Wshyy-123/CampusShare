-- 011：资源分层筛选元数据（教学楼/区域/楼层）与演示数据。
-- 兼容 MySQL 5.7.26；逐列判断后再 ADD，可重复执行。
USE campusshare;

SET @sql = (SELECT IF(COUNT(*) = 0,
    'ALTER TABLE resource ADD COLUMN building VARCHAR(50) NULL COMMENT ''所属教学楼/场馆''',
    'SELECT 1')
    FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'resource' AND COLUMN_NAME = 'building');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @sql = (SELECT IF(COUNT(*) = 0,
    'ALTER TABLE resource ADD COLUMN area VARCHAR(50) NULL COMMENT ''区域，如东区/西区/靠窗''',
    'SELECT 1')
    FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'resource' AND COLUMN_NAME = 'area');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @sql = (SELECT IF(COUNT(*) = 0,
    'ALTER TABLE resource ADD COLUMN floor INT NULL COMMENT ''楼层，数值排序''',
    'SELECT 1')
    FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'resource' AND COLUMN_NAME = 'floor');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

UPDATE resource SET building = '图书馆'
WHERE building IS NULL AND (location LIKE '%图书馆%' OR name LIKE '%图书馆%');
UPDATE resource SET building = '体育馆'
WHERE building IS NULL AND (location LIKE '%体育馆%' OR name LIKE '%体育馆%');
UPDATE resource SET building = '室外运动场'
WHERE building IS NULL AND location LIKE '%室外运动场%';
UPDATE resource SET floor = 1
WHERE floor IS NULL AND resource_type = 'LIBRARY_SEAT' AND (location LIKE '%一楼%' OR location LIKE '%一层%');
UPDATE resource SET floor = 2
WHERE floor IS NULL AND resource_type = 'LIBRARY_SEAT' AND (location LIKE '%二楼%' OR location LIKE '%二层%');
UPDATE resource SET floor = 3
WHERE floor IS NULL AND resource_type = 'CLASSROOM' AND name LIKE '%303%';
UPDATE resource SET floor = 2
WHERE floor IS NULL AND resource_type = 'CLASSROOM' AND (name LIKE '%201%' OR name LIKE '%202%' OR name LIKE '%208%');
UPDATE resource SET floor = 1
WHERE floor IS NULL AND resource_type = 'CLASSROOM' AND (name LIKE '%101%' OR name LIKE '%102%' OR name LIKE '%108%');

INSERT INTO resource (name, location, resource_type, unit_label, enabled, building, area, floor)
SELECT '一号教学楼 A101 教室', '一号教学楼·东区', 'CLASSROOM', 'CLS-A101', TRUE, '一号教学楼', '东区', 1 FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM resource WHERE location = '一号教学楼·东区' AND resource_type = 'CLASSROOM' AND unit_label = 'CLS-A101');
INSERT INTO resource (name, location, resource_type, unit_label, enabled, building, area, floor)
SELECT '一号教学楼 A201 教室', '一号教学楼·东区', 'CLASSROOM', 'CLS-A201', TRUE, '一号教学楼', '东区', 2 FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM resource WHERE location = '一号教学楼·东区' AND resource_type = 'CLASSROOM' AND unit_label = 'CLS-A201');
INSERT INTO resource (name, location, resource_type, unit_label, enabled, building, area, floor)
SELECT '一号教学楼 A1001 教室', '一号教学楼·东区', 'CLASSROOM', 'CLS-A1001', TRUE, '一号教学楼', '东区', 10 FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM resource WHERE location = '一号教学楼·东区' AND resource_type = 'CLASSROOM' AND unit_label = 'CLS-A1001');
INSERT INTO resource (name, location, resource_type, unit_label, enabled, building, area, floor)
SELECT '二号教学楼 B101 教室', '二号教学楼·西区', 'CLASSROOM', 'CLS-B101', TRUE, '二号教学楼', '西区', 1 FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM resource WHERE location = '二号教学楼·西区' AND resource_type = 'CLASSROOM' AND unit_label = 'CLS-B101');
INSERT INTO resource (name, location, resource_type, unit_label, enabled, building, area, floor)
SELECT '二号教学楼 B201 教室', '二号教学楼·西区', 'CLASSROOM', 'CLS-B201', TRUE, '二号教学楼', '西区', 2 FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM resource WHERE location = '二号教学楼·西区' AND resource_type = 'CLASSROOM' AND unit_label = 'CLS-B201');
INSERT INTO resource (name, location, resource_type, unit_label, enabled, building, area, floor)
SELECT '二号教学楼 B1001 教室', '二号教学楼·西区', 'CLASSROOM', 'CLS-B1001', TRUE, '二号教学楼', '西区', 10 FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM resource WHERE location = '二号教学楼·西区' AND resource_type = 'CLASSROOM' AND unit_label = 'CLS-B1001');

INSERT INTO resource (name, location, resource_type, unit_label, enabled, building, area, floor)
SELECT '图书馆二楼 靠窗 C01 座', '图书馆二楼·靠窗', 'LIBRARY_SEAT', 'LIB-C01', TRUE, '图书馆', '靠窗', 2 FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM resource WHERE location = '图书馆二楼·靠窗' AND resource_type = 'LIBRARY_SEAT' AND unit_label = 'LIB-C01');
INSERT INTO resource (name, location, resource_type, unit_label, enabled, building, area, floor)
SELECT '图书馆二楼 靠窗 C02 座', '图书馆二楼·靠窗', 'LIBRARY_SEAT', 'LIB-C02', TRUE, '图书馆', '靠窗', 2 FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM resource WHERE location = '图书馆二楼·靠窗' AND resource_type = 'LIBRARY_SEAT' AND unit_label = 'LIB-C02');
INSERT INTO resource (name, location, resource_type, unit_label, enabled, building, area, floor)
SELECT '图书馆二楼 自习区 C11 座', '图书馆二楼·自习区', 'LIBRARY_SEAT', 'LIB-C11', TRUE, '图书馆', '自习区', 2 FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM resource WHERE location = '图书馆二楼·自习区' AND resource_type = 'LIBRARY_SEAT' AND unit_label = 'LIB-C11');
INSERT INTO resource (name, location, resource_type, unit_label, enabled, building, area, floor)
SELECT '图书馆二楼 自习区 C12 座', '图书馆二楼·自习区', 'LIBRARY_SEAT', 'LIB-C12', TRUE, '图书馆', '自习区', 2 FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM resource WHERE location = '图书馆二楼·自习区' AND resource_type = 'LIBRARY_SEAT' AND unit_label = 'LIB-C12');

INSERT INTO resource (name, location, resource_type, unit_label, enabled, building, area, floor)
SELECT '体育馆 羽毛球 3 号场', '体育馆·羽毛球区', 'BADMINTON', 'BDM-03', TRUE, '体育馆', '羽毛球区', 1 FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM resource WHERE location = '体育馆·羽毛球区' AND resource_type = 'BADMINTON' AND unit_label = 'BDM-03');
INSERT INTO resource (name, location, resource_type, unit_label, enabled, building, area, floor)
SELECT '体育馆 乒乓球 1 号桌', '体育馆·乒乓球区', 'TABLE_TENNIS', 'TBL-01', TRUE, '体育馆', '乒乓球区', 1 FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM resource WHERE location = '体育馆·乒乓球区' AND resource_type = 'TABLE_TENNIS' AND unit_label = 'TBL-01');
INSERT INTO resource (name, location, resource_type, unit_label, enabled, building, area, floor)
SELECT '室外 网球 2 号场', '室外运动场·网球区', 'TENNIS', 'TNS-02', TRUE, '室外运动场', '网球区', 1 FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM resource WHERE location = '室外运动场·网球区' AND resource_type = 'TENNIS' AND unit_label = 'TNS-02');
