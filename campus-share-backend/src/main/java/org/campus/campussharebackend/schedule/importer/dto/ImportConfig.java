package org.campus.campussharebackend.schedule.importer.dto;

import java.time.LocalDate;
import java.util.List;

/**
 * 周期课表导入的学期配置：第一教学周起始日期与节次起止时间表。
 *
 * @param firstWeekStartDate 第一教学周周一日期
 * @param periods 节次时间表，按节次号匹配开始/结束时刻
 */
public record ImportConfig(LocalDate firstWeekStartDate, List<Period> periods) {

    public record Period(int period, String startTime, String endTime) {
    }

    public Period periodAt(int period) {
        if (periods == null) return null;
        return periods.stream().filter(p -> p != null && p.period() == period).findFirst().orElse(null);
    }
}
