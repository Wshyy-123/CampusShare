package org.campus.campussharebackend.integration.dto;

import java.util.List;

public record ScheduleExchangeRequest(String batchId, String source, List<Course> courses) {

    public record Course(
            String unitLabel,
            String location,
            String date,
            String startTime,
            String endTime,
            String courseName,
            String teacher,
            String className) {
    }
}
