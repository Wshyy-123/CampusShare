package org.campus.campussharebackend.integration.vo;

import java.util.List;

public record ScheduleExchangeVO(
        String batchId,
        int acceptedCount,
        boolean duplicate,
        List<String> scheduleIds,
        String message) {
}
