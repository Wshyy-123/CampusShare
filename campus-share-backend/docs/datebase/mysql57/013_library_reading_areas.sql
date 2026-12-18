-- Optional sample data for the CampusShare library map. Run in the selected
-- project database after the floor/area columns exist. No booking or opening changes.
SET NAMES utf8mb4;
START TRANSACTION;
SELECT id FROM resource_catalog_guard WHERE id = 1 FOR UPDATE;

-- Only target the original A-zone sample seats. Keep their IDs and locations.
UPDATE resource
SET area = '综合阅览区', building = '图书馆', floor = 1
WHERE resource_type = 'LIBRARY_SEAT' AND location = '图书馆一楼'
  AND ((unit_label = 'A-01' AND name = '图书馆A区01座')
    OR (unit_label = 'A-02' AND name = '图书馆A区02座'))
  AND (area IS NULL OR area = '')
  AND (building IS NULL OR building = '图书馆') AND (floor IS NULL OR floor = 1);

-- Existing 011 samples retain their unit labels. The clean demo export lacks
-- these four seats, so add only missing labels in that installation.
-- Inherit the resource columns' collation on both old and fresh installations.
CREATE TEMPORARY TABLE campusshare_reading_samples ENGINE=InnoDB AS
SELECT unit_label AS code, area AS old_area, area AS new_area FROM resource WHERE 1=0;
INSERT INTO campusshare_reading_samples VALUES
  ('LIB-C01', '靠窗', '人文社科阅览区'),
  ('LIB-C02', '靠窗', '自然科学阅览区'),
  ('LIB-C11', '自习区', '报刊阅览区'),
  ('LIB-C12', '自习区', '电子阅览区');

UPDATE resource r
JOIN campusshare_reading_samples s ON r.unit_label = s.code
LEFT JOIN resource existing ON existing.resource_type = 'LIBRARY_SEAT'
  AND existing.unit_label = s.code AND existing.location = CONCAT('图书馆二楼·', s.new_area)
SET r.area = s.new_area, r.location = CONCAT('图书馆二楼·', s.new_area),
    r.name = CONCAT('图书馆二楼 ', s.new_area, ' ', RIGHT(s.code, 3), ' 座')
WHERE r.resource_type = 'LIBRARY_SEAT' AND r.building = '图书馆' AND r.floor = 2
  AND r.area = s.old_area AND r.location = CONCAT('图书馆二楼·', s.old_area)
  AND r.name = CONCAT('图书馆二楼 ', s.old_area, ' ', RIGHT(s.code, 3), ' 座')
  AND existing.id IS NULL;

INSERT INTO resource (name, location, resource_type, unit_label, enabled, building, area, floor)
SELECT CONCAT('图书馆二楼 ', s.new_area, ' ', RIGHT(s.code, 3), ' 座'),
       CONCAT('图书馆二楼·', s.new_area), 'LIBRARY_SEAT', s.code, TRUE, '图书馆', s.new_area, 2
FROM campusshare_reading_samples s
WHERE NOT EXISTS (SELECT 1 FROM resource r WHERE r.resource_type = 'LIBRARY_SEAT' AND r.unit_label = s.code)
ORDER BY s.code;
DROP TEMPORARY TABLE campusshare_reading_samples;
COMMIT;
