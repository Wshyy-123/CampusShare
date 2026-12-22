package org.campus.campussharebackend.reservation.mapper;

import org.campus.campussharebackend.reservation.entity.ReservationRecord;
import org.campus.campussharebackend.reservation.entity.ReservationRow;
import java.time.LocalDateTime;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface ReservationRepository {
    @org.apache.ibatis.annotations.Update("UPDATE reservation SET check_in_at=#{now} WHERE id=#{id}")
    void autoEnter(@Param("id") long id, @Param("now") LocalDateTime now);

    @org.apache.ibatis.annotations.Select("SELECT id FROM app_user WHERE id=#{id} FOR UPDATE")
    Long lockOwner(@Param("id") long id);

    @org.apache.ibatis.annotations.Select("""
            SELECT COUNT(*) FROM reservation b JOIN resource r ON r.id=b.resource_id
            WHERE b.user_id=#{owner} AND r.resource_type='LIBRARY_SEAT' AND b.status IN ('RESERVED','CHECKED_IN')
              AND b.end_at>#{now} AND b.start_at<#{until}
            """)
    int countActiveSeats(@Param("owner") long owner, @Param("now") LocalDateTime now, @Param("until") LocalDateTime until);

    @org.apache.ibatis.annotations.Update("""
            UPDATE reservation SET status=#{status}, cancel_reason=#{cancelReason},
                   review_reason=#{reason}, updated_at=#{now}
            WHERE id=#{id} AND status='PENDING_APPROVAL'
            """)
    int reviewClassroom(@Param("id") long id, @Param("status") String status,
                        @Param("cancelReason") String cancelReason, @Param("reason") String reason,
                        @Param("now") LocalDateTime now);

    List<ReservationRow> personal(@Param("owner") long owner, @Param("mode") String mode,
                                  @Param("start") LocalDateTime start, @Param("end") LocalDateTime end,
                                  @Param("exclude") Long exclude);

    record Incident(String reservationId, String name, String reason, LocalDateTime occurredAt) {}

    @org.apache.ibatis.annotations.Select("""
            SELECT CAST(v.reservation_id AS CHAR(30)), r.name, v.violation_type, v.occurred_at
            FROM violation_record v JOIN reservation b ON b.id=v.reservation_id
            JOIN resource r ON r.id=b.resource_id
            LEFT JOIN credit_appeal a ON a.violation_id=v.id
            WHERE COALESCE(a.decision,'')!='APPROVED' AND v.user_id=#{owner} AND b.user_id=#{owner} AND v.occurred_at BETWEEN #{since} AND #{now}
            ORDER BY v.occurred_at DESC
            """)
    List<Incident> incidents(@Param("owner") long owner, @Param("since") LocalDateTime since,
                             @Param("now") LocalDateTime now);

    @org.apache.ibatis.annotations.Select("""
            SELECT COUNT(DISTINCT b.id) FROM reservation b JOIN reservation_event e ON e.reservation_id=b.id
            WHERE b.user_id=#{owner} AND e.event_type='COMPLETED'
              AND NOT EXISTS (SELECT 1 FROM violation_record v WHERE v.reservation_id=b.id)
              AND e.occurred_at BETWEEN #{since} AND #{now}
            """)
    int completed(@Param("owner") long owner, @Param("since") LocalDateTime since,
                  @Param("now") LocalDateTime now);


    ReservationRecord findByUserAndClientRequestId(@Param("userId") long userId,
                                                   @Param("clientRequestId") String clientRequestId);

    ReservationRecord lockByUserAndClientRequestId(@Param("userId") long userId,
                                                   @Param("clientRequestId") String clientRequestId);

    List<ReservationRecord> lockConflicts(@Param("resourceId") long resourceId,
                                          @Param("start") LocalDateTime start,
                                          @Param("end") LocalDateTime end,
                                          @Param("includeCompleted") boolean includeCompleted);

    int insert(ReservationRecord record);

    void insertEvent(@Param("reservationId") long reservationId,
                     @Param("eventType") String eventType,
                     @Param("operatorId") Long operatorId,
                     @Param("occurredAt") LocalDateTime occurredAt,
                     @Param("requestId") String requestId,
                     @Param("reason") String reason);

    org.campus.campussharebackend.reservation.entity.AdminReservationRow findAdminDetail(@Param("id") long id);

    ReservationRow findDetail(@Param("id") long id, @Param("userId") long userId);

    long countMine(@Param("userId") long userId,
                   @Param("status") String status,
                   @Param("from") LocalDateTime from,
                   @Param("to") LocalDateTime to,
                   @Param("resourceTypes") java.util.Set<String> resourceTypes);

    List<ReservationRow> listMine(@Param("userId") long userId,
                                  @Param("status") String status,
                                  @Param("from") LocalDateTime from,
                                  @Param("to") LocalDateTime to,
                                  @Param("resourceTypes") java.util.Set<String> resourceTypes,
                                  @Param("offset") long offset,
                                  @Param("size") int size);

    long countAdmin(@Param("location") String location,
                    @Param("from") LocalDateTime from,
                    @Param("to") LocalDateTime to,
                    @Param("status") String status,
                    @Param("resourceTypes") java.util.Set<String> resourceTypes);

    List<org.campus.campussharebackend.reservation.entity.AdminReservationRow> listAdmin(
            @Param("location") String location,
            @Param("from") LocalDateTime from,
            @Param("to") LocalDateTime to,
            @Param("status") String status,
            @Param("resourceTypes") java.util.Set<String> resourceTypes,
            @Param("offset") long offset,
            @Param("size") int size);

    List<org.campus.campussharebackend.reservation.entity.AdminReservationRow> listAdminForExport(
            @Param("location") String location,
            @Param("from") LocalDateTime from,
            @Param("to") LocalDateTime to,
            @Param("status") String status,
            @Param("resourceTypes") java.util.Set<String> resourceTypes);
}
