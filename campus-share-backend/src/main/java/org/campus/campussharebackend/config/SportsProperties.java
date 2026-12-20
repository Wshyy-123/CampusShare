package org.campus.campussharebackend.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * 教室与体育场所共用的扫码签到窗口。
 */
@Component
@org.springframework.validation.annotation.Validated
@ConfigurationProperties(prefix = "app.sports")
public class SportsProperties {

    /** 允许提前签到的分钟数，固定为 5。 */
    @jakarta.validation.constraints.Min(5) @jakarta.validation.constraints.Max(5)
    private int checkInEarlyMinutes = 5;

    /** 允许签到的最晚分钟数，默认 15（预约开始后 15 分钟）。 */
    @jakarta.validation.constraints.Min(15) @jakarta.validation.constraints.Max(15)
    private int checkInGraceMinutes = 15;

    public int getCheckInEarlyMinutes() {
        return checkInEarlyMinutes;
    }

    public void setCheckInEarlyMinutes(int checkInEarlyMinutes) {
        this.checkInEarlyMinutes = checkInEarlyMinutes;
    }

    public int getCheckInGraceMinutes() {
        return checkInGraceMinutes;
    }

    public void setCheckInGraceMinutes(int checkInGraceMinutes) {
        this.checkInGraceMinutes = checkInGraceMinutes;
    }
}
