package org.campus.campussharebackend.reservation.vo;

public record AdminReservationVO(
        String reservationId,
        String resourceId,
        String resourceName,
        String resourceType,
        String location,
        String unitLabel,
        String userAccount,
        String userDisplayName,
        String startTime,
        String endTime,
        String status,
        String createdAt,
        String arrivalDeadline,
        String cancelReason,
        String reviewReason,
        String applicationReason
) {
}
