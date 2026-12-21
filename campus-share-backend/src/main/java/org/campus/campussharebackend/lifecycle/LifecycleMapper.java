package org.campus.campussharebackend.lifecycle;

import java.time.LocalDateTime;
import java.util.List;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

public interface LifecycleMapper {
    record Resource(long id, String resourceType, boolean enabled) {}
    record Reservation(long id, long userId, long resourceId, LocalDateTime startAt,
                       LocalDateTime endAt, LocalDateTime acceptedAt, String status,
                       LocalDateTime checkInAt) {}
    record Away(String kind, LocalDateTime since) {}
    @Select("""
            SELECT event_type, occurred_at FROM reservation_event
            WHERE reservation_id=#{id} AND event_type IN ('TEMP_LEAVE','TEMP_RETURN','TEMP_EXIT')
            ORDER BY id DESC LIMIT 1
            """)
    Away lastAway(long id);

    @Select("""
            SELECT occurred_at FROM reservation_event WHERE reservation_id=#{id}
            AND event_type='TEMP_LEAVE' ORDER BY id DESC LIMIT 1
            """)
    LocalDateTime awaySince(long id);

    @Update("UPDATE reservation SET status='COMPLETED',updated_at=#{now} WHERE id=#{id} AND status='CHECKED_IN'")
    int finishSeat(@Param("id") long id, @Param("now") LocalDateTime now);

    @Insert("INSERT INTO violation_record(reservation_id,user_id,violation_type,occurred_at) VALUES(#{id},#{user},#{kind},#{now})")
    void seatPenalty(@Param("id") long id,@Param("user") long user,@Param("kind") String kind,@Param("now") LocalDateTime now);

    @Select("""
            SELECT r.id,r.resource_id FROM reservation r JOIN resource s ON s.id=r.resource_id
            WHERE s.resource_type='LIBRARY_SEAT' AND r.status='CHECKED_IN' AND r.id>#{after}
            AND (r.end_at <= #{now} OR EXISTS (SELECT 1 FROM reservation_event e WHERE e.reservation_id=r.id
                AND e.event_type='TEMP_LEAVE' AND e.occurred_at <= #{cutoff}
                AND NOT EXISTS (SELECT 1 FROM reservation_event t WHERE t.reservation_id=r.id AND t.event_type='TEMP_RETURN' AND t.id>e.id)))
            ORDER BY r.id LIMIT 100
            """)
    List<Candidate> endingSeats(@Param("now") LocalDateTime now,@Param("cutoff") LocalDateTime cutoff,@Param("after") long after);

    record Candidate(long id, long resourceId) {}
    record Admin(long id, String role, boolean enabled) {}

    @Select("SELECT id, user_id, resource_id, start_at, end_at, accepted_at, status, check_in_at FROM reservation WHERE resource_id = #{resourceId} AND status IN ('PENDING_APPROVAL','RESERVED','CHECKED_IN') ORDER BY id FOR UPDATE")
    List<Reservation> lockAllActive(long resourceId);

    @Select("SELECT id FROM reservation WHERE resource_id = #{resourceId} ORDER BY id FOR UPDATE")
    List<Long> lockHistoryIds(long resourceId);

    @Select("SELECT id, role, enabled FROM app_user WHERE account = #{account}")
    Admin findAdmin(String account);

    @Select("SELECT id, resource_type, enabled FROM resource WHERE id = #{id} FOR UPDATE")
    Resource lockResource(long id);

    String OVERLAPPING_RESERVATIONS = """
            SELECT id, user_id, resource_id, start_at, end_at, accepted_at, status, check_in_at
            FROM reservation WHERE resource_id = #{resourceId}
              AND status IN ('PENDING_APPROVAL', 'RESERVED', 'CHECKED_IN')
              AND start_at < #{end} AND end_at > #{start}
            ORDER BY id
            """;

    @Select(OVERLAPPING_RESERVATIONS)
    List<Reservation> findAffected(@Param("resourceId") long resourceId,
                                  @Param("start") LocalDateTime start, @Param("end") LocalDateTime end);

    @Select(OVERLAPPING_RESERVATIONS + " FOR UPDATE")
    List<Reservation> lockAffected(@Param("resourceId") long resourceId,
                                   @Param("start") LocalDateTime start, @Param("end") LocalDateTime end);

    @Select("""
            SELECT id, user_id, resource_id, start_at, end_at, accepted_at, status, check_in_at
            FROM reservation WHERE id = #{id} FOR UPDATE
            """)
    Reservation lockReservation(long id);

    @Insert("""
            INSERT INTO resource_block(resource_id, block_type, start_at, end_at, reason)
            VALUES(#{resourceId}, 'DISABLED', #{start}, #{end}, #{reason})
            """)
    void insertDisable(@Param("resourceId") long resourceId, @Param("start") LocalDateTime start,
                       @Param("end") LocalDateTime end, @Param("reason") String reason);

    // A locking read is required even if this transaction previously established a snapshot.
    @Select("""
            SELECT id FROM resource_block WHERE resource_id = #{resourceId}
              AND start_at < #{end} AND end_at > #{start}
            ORDER BY id LIMIT 1 FOR UPDATE
            """)
    Long lockOverlappingBlock(@Param("resourceId") long resourceId,
                               @Param("start") LocalDateTime start, @Param("end") LocalDateTime end);

    @Update("""
            UPDATE reservation SET status = 'CANCELLED', cancel_reason = #{reason}, updated_at = #{now}
            WHERE id = #{id} AND status IN ('PENDING_APPROVAL', 'RESERVED', 'CHECKED_IN')
            """)
    int cancel(@Param("id") long id, @Param("reason") String reason, @Param("now") LocalDateTime now);

    @Insert("""
            INSERT INTO reservation_event(reservation_id, event_type, operator_id, occurred_at, request_id, reason)
            VALUES(#{id}, 'CANCELLED', #{operatorId}, #{now}, #{requestId}, #{reason})
            """)
    void insertEvent(@Param("id") long id, @Param("operatorId") Long operatorId,
                     @Param("now") LocalDateTime now, @Param("requestId") String requestId,
                     @Param("reason") String reason);

    @Insert("""
            INSERT INTO reservation_event(reservation_id, event_type, operator_id, occurred_at, request_id, reason, detail_json)
            VALUES(#{id}, 'CANCELLED', #{operatorId}, #{now}, #{requestId}, 'COURSE_CONFLICT', #{detailJson})
            """)
    void insertCourseConflictEvent(@Param("id") long id, @Param("operatorId") long operatorId,
                                   @Param("now") LocalDateTime now, @Param("requestId") String requestId,
                                   @Param("detailJson") String detailJson);

    @Insert("""
            INSERT INTO violation_record(reservation_id, user_id, violation_type, occurred_at)
            VALUES(#{id}, #{userId}, 'NO_SHOW', #{now})
            """)
    void insertViolation(@Param("id") long id, @Param("userId") long userId,
                         @Param("now") LocalDateTime now);

    @Select("""
            SELECT r.id, r.resource_id FROM reservation r JOIN resource s ON s.id = r.resource_id
            WHERE s.resource_type = 'LIBRARY_SEAT' AND r.status = 'RESERVED'
              AND r.check_in_at IS NULL AND (r.arrival_deadline <= #{cutoff} OR r.end_at <= #{cutoff} OR r.arrival_deadline IS NULL) AND r.id > #{afterId}
            ORDER BY r.id LIMIT #{limit}
            """)
    List<Candidate> findExpiredSeats(@Param("cutoff") LocalDateTime cutoff,
                                     @Param("afterId") long afterId, @Param("limit") int limit);
}
