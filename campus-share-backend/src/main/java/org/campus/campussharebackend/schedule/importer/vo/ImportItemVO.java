package org.campus.campussharebackend.schedule.importer.vo;

import java.util.List;

/** 一条源文件行或周期展开时段的处置及其关联预约。 */
public record ImportItemVO(
        int rowNumber, String resourceId, String resourceName, String startAt, String endAt,
        String status, String reason, String expandedFrom, String code, String note,
        String scheduleId, String sourceBatchId, List<AffectedReservationVO> affectedReservations) {

    public record AffectedReservationVO(String reservationId, String startAt, String endAt, String status,
                                        boolean willCancel) {}
}
