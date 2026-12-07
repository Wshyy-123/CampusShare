package org.campus.campussharebackend.reservation.vo;

/** 取消时留存的快照，课表或资源随后变更也不改变预约历史。 */
public record CourseConflictDetails(
        String resourceId, String resourceName, String reservationStartAt, String reservationEndAt,
        String courseStartAt, String courseEndAt, String scheduleId, String batchId,
        String fileName, String importType, int rowNumber, String expandedFrom, String courseNote) {}
