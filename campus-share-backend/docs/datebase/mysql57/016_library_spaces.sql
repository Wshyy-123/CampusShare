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

-- Migrate the original sample room, preserving its reservation IDs.
UPDATE resource SET resource_type='SEMINAR_2',name='图书馆研讨间201'
WHERE id=502 AND resource_type='DISCUSSION_ROOM' AND name='图书馆讨论室201';
INSERT INTO resource(name,location,resource_type,unit_label,enabled,building,area,floor)
SELECT CONCAT('图书馆',s.title), '图书馆二楼',s.kind,s.code,1,'图书馆','多元空间',2
FROM (
 SELECT '研讨间201' title,'SEMINAR_2' kind,'201室' code
 UNION ALL SELECT '研讨间202','SEMINAR_3','202室'
 UNION ALL SELECT '研讨间203','SEMINAR_6','203室'
 UNION ALL SELECT '职达空间204','CAREER_ROOM','204室'
 UNION ALL SELECT '单人静音舱01','QUIET_POD','Q01'
 UNION ALL SELECT '单人静音舱02','QUIET_POD','Q02'
 UNION ALL SELECT '多人静音舱03','GROUP_POD','Q03'
) s LEFT JOIN resource r ON r.unit_label=s.code AND r.location='图书馆二楼'
WHERE r.id IS NULL;
INSERT INTO resource_opening(resource_id,start_at,end_at,note)
SELECT r.id, d.dt + INTERVAL IF(r.resource_type='QUIET_POD',450,480) MINUTE,
 d.dt + INTERVAL IF(r.resource_type='QUIET_POD',22,20) HOUR,'图书馆多元空间示例开放'
FROM resource r CROSS JOIN (
 SELECT CURDATE()+INTERVAL (a.n+10*b.n) DAY dt FROM
 (SELECT 0 n UNION SELECT 1 UNION SELECT 2 UNION SELECT 3 UNION SELECT 4 UNION SELECT 5 UNION SELECT 6 UNION SELECT 7 UNION SELECT 8 UNION SELECT 9) a
 CROSS JOIN (SELECT 0 n UNION SELECT 1 UNION SELECT 2) b
) d LEFT JOIN resource_opening o ON o.resource_id=r.id AND o.start_at<d.dt+INTERVAL 1 DAY AND o.end_at>d.dt
WHERE r.location='图书馆二楼' AND r.resource_type IN ('SEMINAR_2','SEMINAR_3','SEMINAR_6','CAREER_ROOM','QUIET_POD','GROUP_POD')
AND r.enabled=1 AND o.id IS NULL;
