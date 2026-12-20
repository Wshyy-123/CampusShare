package org.campus.campussharebackend.export;

import org.campus.campussharebackend.auth.CurrentUser;
import org.campus.campussharebackend.auth.CurrentUserProvider;
import org.campus.campussharebackend.common.BusinessException;
import org.campus.campussharebackend.common.TimeFormats;
import org.campus.campussharebackend.reservation.service.ReservationService;
import org.campus.campussharebackend.reservation.vo.AdminReservationVO;
import org.campus.campussharebackend.schedule.service.ScheduleService;
import org.campus.campussharebackend.schedule.entity.ScheduleRow;
import org.campus.campussharebackend.schedule.TeachingNotes;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;

/**
 * 课表与预约记录导出（XIA-36/37/38/39）。
 *
 * <p>筛选条件与页面/管理接口一致；Excel 与 CSV 使用同一份表头和数据，便于互相核对。
 * 时间统一转换为 Asia/Shanghai 的可读格式，ID 与编号按字符串原样输出。</p>
 */
@Service
public class ExportService {

    private static final DateTimeFormatter READABLE = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private static final List<String> RESERVATION_HEADERS = List.of(
            "预约号", "资源编号", "资源名称", "资源类型", "位置", "编号标签",
            "预约人账号", "预约人姓名", "开始时间", "结束时间", "状态",
            "取消原因", "创建时间", "最晚确认时间");

    private static final List<String> SCHEDULE_HEADERS = List.of(
            "资源编号", "日期", "开始时间", "结束时间", "课程说明");

    private final ReservationService reservationService;
    private final ScheduleService scheduleService;
    private final CurrentUserProvider currentUserProvider;
    private final Clock clock;

    public ExportService(ReservationService reservationService,
                         ScheduleService scheduleService,
                         CurrentUserProvider currentUserProvider,
                         Clock clock) {
        this.reservationService = reservationService;
        this.scheduleService = scheduleService;
        this.currentUserProvider = currentUserProvider;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public ExportFile exportReservations(ExportFormat format, String location, LocalDate date, String status,
                                         String category) {
        requireAdmin();
        List<AdminReservationVO> rows = reservationService.adminExport(location, date, status, category);
        List<List<String>> data = new ArrayList<>(rows.size());
        for (AdminReservationVO row : rows) {
            data.add(List.of(
                    value(row.reservationId()), value(row.resourceId()), value(row.resourceName()),
                    value(row.resourceType()), value(row.location()), value(row.unitLabel()),
                    value(row.userAccount()), value(row.userDisplayName()),
                    human(row.startTime()), human(row.endTime()), value(row.status()),
                    value(row.cancelReason()), human(row.createdAt()), human(row.arrivalDeadline())));
        }
        return build(format, "预约记录", date == null ? "" : "-" + date,
                RESERVATION_HEADERS, data, "预约记录");
    }

    @Transactional(readOnly = true)
    public ExportFile exportSchedules(ExportFormat format, Long resourceId, LocalDate date) {
        requireAdmin();
        // 只导出可回导的教学占用（TEACHING），列与 docs/testing/schedule-import-date-template.csv 对齐
        List<ScheduleRow> rows = scheduleService.teachingForExport(resourceId, date);
        List<List<String>> data = new ArrayList<>(rows.size());
        for (ScheduleRow row : rows) {
            data.add(List.of(
                    Long.toString(row.getResourceId()), row.getStartAt().toLocalDate().toString(),
                    exportTime(row.getStartAt(), row.getStartAt().toLocalDate()),
                    exportTime(row.getEndAt(), row.getStartAt().toLocalDate()),
                    TeachingNotes.content(row.getNote(), row.getSourceBatchId())));
        }
        return build(format, "课表", date == null ? "" : "-" + date, SCHEDULE_HEADERS, data, "课表");
    }

    private static String exportTime(java.time.LocalDateTime value, LocalDate rowDate) {
        if (value.toLocalDate().equals(rowDate) && value.getSecond() == 0 && value.getNano() == 0)
            return value.format(DateTimeFormatter.ofPattern("HH:mm"));
        return TimeFormats.format(value);
    }

    private ExportFile build(ExportFormat format, String baseName, String suffix,
                             List<String> headers, List<List<String>> rows, String sheetName) {
        byte[] content = format == ExportFormat.CSV
                ? TabularExportWriter.csv(headers, rows)
                : TabularExportWriter.xlsx(sheetName, headers, rows);
        String filename = baseName + suffix + "." + format.extension();
        return new ExportFile(filename, format.contentType(), content);
    }

    private void requireAdmin() {
        CurrentUser user = currentUserProvider.require();
        if (!"RESOURCE_ADMIN".equals(user.role())) {
            throw new BusinessException(403, "FORBIDDEN", "无权限导出");
        }
    }

    private static String value(String text) {
        return text == null ? "" : text;
    }

    private static String human(String iso) {
        if (iso == null || iso.isBlank()) {
            return "";
        }
        try {
            return OffsetDateTime.parse(iso)
                    .atZoneSameInstant(TimeFormats.BUSINESS_ZONE)
                    .format(READABLE);
        } catch (DateTimeParseException exception) {
            return iso;
        }
    }
}
