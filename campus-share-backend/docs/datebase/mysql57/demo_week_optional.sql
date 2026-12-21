-- Only run on a separate demo copy. Never overwrite existing daily opening arrangements.
INSERT INTO resource_opening(resource_id,start_at,end_at,note)
SELECT r.id, d.day_at + INTERVAL 8 HOUR, d.day_at + INTERVAL 22 HOUR, 'CampusShare demo week'
FROM resource r CROSS JOIN (
 SELECT CURDATE() + INTERVAL n DAY AS day_at FROM
 (SELECT 0 n UNION ALL SELECT 1 UNION ALL SELECT 2 UNION ALL SELECT 3 UNION ALL SELECT 4 UNION ALL SELECT 5 UNION ALL SELECT 6) nums
) d
LEFT JOIN resource_opening o ON o.resource_id=r.id AND o.start_at < d.day_at + INTERVAL 1 DAY AND o.end_at>d.day_at
WHERE r.enabled=1 AND o.id IS NULL;
