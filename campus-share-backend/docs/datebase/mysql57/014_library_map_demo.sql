-- Optional sample seats for the five reading areas. Run after 013 in a demo database.
-- Only newly added seats receive seven days of openings. Existing schedules are untouched.
SET NAMES utf8mb4;
SET time_zone = '+08:00';
START TRANSACTION;
SELECT id FROM resource_catalog_guard WHERE id = 1 FOR UPDATE;
CREATE TEMPORARY TABLE map_demo_area (
  prefix CHAR(1) PRIMARY KEY, title VARCHAR(30), level_no INT, first_no INT
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
INSERT INTO map_demo_area VALUES
  ('A','综合阅览区',1,3), ('B','人文社科阅览区',2,1), ('C','自然科学阅览区',2,1),
  ('D','报刊阅览区',2,1), ('E','电子阅览区',2,1);
CREATE TEMPORARY TABLE map_demo_number (n INT PRIMARY KEY);
INSERT INTO map_demo_number VALUES (1),(2),(3),(4),(5),(6),(7),(8),(9),(10),(11);
CREATE TEMPORARY TABLE map_demo_new AS
SELECT unit_label, area, floor, location FROM resource WHERE 1=0;
INSERT INTO map_demo_new
SELECT CONCAT(a.prefix,'-',LPAD(d.n,2,'0')), a.title, a.level_no,
       CONCAT(IF(a.level_no=1,'图书馆一楼·','图书馆二楼·'),a.title)
FROM map_demo_area a JOIN map_demo_number d ON d.n >= a.first_no;
DELETE n FROM map_demo_new n JOIN resource r
  ON r.resource_type='LIBRARY_SEAT' AND r.unit_label=n.unit_label;
INSERT INTO resource (name,location,resource_type,unit_label,enabled,building,area,floor)
SELECT CONCAT(area,' ',unit_label,' 座'),location,'LIBRARY_SEAT',unit_label,TRUE,'图书馆',area,floor
FROM map_demo_new ORDER BY unit_label;
INSERT INTO resource_opening (resource_id,start_at,end_at,note)
SELECT r.id, TIMESTAMP(DATE_ADD(CURDATE(),INTERVAL d.n DAY),'07:30:00'),
       TIMESTAMP(DATE_ADD(CURDATE(),INTERVAL d.n DAY),'22:30:00'),'模拟开放｜图书馆阅览座位'
FROM map_demo_new n JOIN resource r ON r.unit_label=n.unit_label
  AND r.location=n.location AND r.resource_type='LIBRARY_SEAT'
CROSS JOIN (SELECT 0 n UNION ALL SELECT 1 UNION ALL SELECT 2 UNION ALL SELECT 3
            UNION ALL SELECT 4 UNION ALL SELECT 5 UNION ALL SELECT 6) d;
DROP TEMPORARY TABLE map_demo_new, map_demo_number, map_demo_area;
COMMIT;
