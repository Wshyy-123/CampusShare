package org.campus.campussharebackend.schedule.importer.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.campus.campussharebackend.auth.CurrentUserProvider;
import org.campus.campussharebackend.common.BusinessException;
import org.campus.campussharebackend.common.TimeFormats;
import org.campus.campussharebackend.lifecycle.LifecycleMapper;
import org.campus.campussharebackend.resource.entity.BlockRecord;
import org.campus.campussharebackend.resource.mapper.ResourceMapper;
import org.campus.campussharebackend.resource.entity.ResourceRecord;
import org.campus.campussharebackend.schedule.mapper.ScheduleRepository;
import org.campus.campussharebackend.schedule.importer.dto.ImportConfig;
import org.campus.campussharebackend.schedule.importer.dto.ImportPreviewRequest;
import org.campus.campussharebackend.schedule.importer.dto.ImportRow;
import org.campus.campussharebackend.schedule.importer.mapper.ImportBatchRecord;
import org.campus.campussharebackend.schedule.importer.mapper.ImportBatchRepository;
import org.campus.campussharebackend.schedule.importer.vo.ImportConfirmResultVO;
import org.campus.campussharebackend.schedule.importer.vo.ImportItemVO;
import org.campus.campussharebackend.schedule.importer.vo.ImportPreviewVO;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ScheduleImportService {

    private static final DateTimeFormatter DATE = DateTimeFormatter.ISO_LOCAL_DATE;
    private static final DateTimeFormatter HM = DateTimeFormatter.ofPattern("HH:mm")
            .withResolverStyle(java.time.format.ResolverStyle.STRICT);
    private static final String READY = "READY";
    private static final String ERROR = "ERROR";
    private static final String PENDING = "PENDING";

    private final ScheduleRepository schedules;
    private final ResourceMapper resources;
    private final LifecycleMapper lifecycle;
    private final ImportBatchRepository batches;
    private final CurrentUserProvider users;
    private final ObjectMapper json;
    private final java.time.Clock clock;

    public ScheduleImportService(ScheduleRepository schedules, ResourceMapper resources, LifecycleMapper lifecycle,
                                 ImportBatchRepository batches, CurrentUserProvider users, ObjectMapper json,
                                 @org.springframework.beans.factory.annotation.Qualifier("lifecycleClock") java.time.Clock clock) {
        this.schedules = schedules;
        this.resources = resources;
        this.lifecycle = lifecycle;
        this.batches = batches;
        this.users = users;
        this.json = json;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public ImportPreviewVO preview(ImportPreviewRequest request) {
        requireAdmin();
        validateRequest(request);
        List<ImportItemVO> items = new ArrayList<>();
        if (request.rows() == null || request.rows().isEmpty()) {
            return ImportPreviewVO.of(items);
        }
        for (ImportRow row : request.rows()) {
            items.addAll(previewRow(request, row));
        }
        return ImportPreviewVO.of(items);
    }

    @Transactional
    public ImportConfirmResultVO confirm(ImportPreviewRequest request) {
        requireAdmin();
        validateRequest(request);
        var current = users.require();

        ImportBatchRecord batch = new ImportBatchRecord();
        batch.setImportType(request.importType());
        batch.setFileName(truncate(request.fileName(), 255));
        batch.setConfigJson(writeConfig(request));
        batch.setOperatorId(current.userId());
        batch.setOperatorName(current.displayName());
        batch.setStatus("CONFIRMED");
        batch.setSuccessCount(0);
        batch.setErrorCount(0);
        batch.setPendingCount(0);
        batch.setCreatedAt(TimeFormats.now(clock));
        batch.setConfirmedAt(TimeFormats.now(clock));
        batches.insert(batch);

        List<ImportConfirmResultVO.ImportWrittenVO> written = new ArrayList<>();
        List<ImportItemVO> errors = new ArrayList<>();
        int success = 0, error = 0, pending = 0;

        List<ImportRow> rows = request.rows() == null ? List.of() : request.rows();
        for (ImportRow row : rows) {
            List<ExpandedSlot> slots;
            try {
                slots = expand(request, row);
            } catch (ImportException e) {
                errors.add(ImportItemVO.error(rowNumber(row), e.getMessage()));
                error++;
                continue;
            }
            for (ExpandedSlot slot : slots) {
                // Booking, disabling and import must serialize on the same resource.
                var lockedResource = resources.lockById(slot.resourceId());
                if (lockedResource == null || !lockedResource.isEnabled()) {
                    errors.add(pendingItem(slot, "资源不存在或已停用，请重新预览"));
                    pending++;
                    continue;
                }
                String conflict = lockedConflict(slot.resourceId(), slot.startAt(), slot.endAt());
                if (conflict != null) {
                    errors.add(pendingItem(slot, conflict));
                    pending++;
                    continue;
                }
                BlockRecord record = new BlockRecord();
                record.setResourceId(slot.resourceId());
                record.setBlockType("TEACHING");
                record.setStartAt(slot.startAt());
                record.setEndAt(slot.endAt());
                record.setReason(teachingReason(slot.note()));
                record.setSourceBatchId(batch.getId());
                schedules.insertTeachingBlock(record);
                written.add(new ImportConfirmResultVO.ImportWrittenVO(
                        Long.toString(record.getId()), Long.toString(slot.resourceId()), slot.resourceName(),
                        TimeFormats.format(slot.startAt()), TimeFormats.format(slot.endAt()), slot.note()));
                success++;
                schedules.audit(slot.resourceId(), "TEACHING", record.getId(), "CREATE",
                        current.userId(), TimeFormats.now(clock),
                        org.campus.campussharebackend.common.RequestIdContext.get(), null,
                        auditAfter(slot));
            }
        }

        batch.setSuccessCount(success);
        batch.setErrorCount(error);
        batch.setPendingCount(pending);
        batches.updateCounts(batch);

        return new ImportConfirmResultVO(Long.toString(batch.getId()), success, error, pending, written, errors);
    }

    @Transactional(readOnly = true)
    public ImportBatchRecord findBatch(String batchId) {
        requireAdmin();
        long id;
        try {
            id = Long.parseLong(batchId == null ? "" : batchId.trim());
        } catch (NumberFormatException e) {
            throw new BusinessException(404, "BATCH_NOT_FOUND", "导入批次不存在");
        }
        ImportBatchRecord record = batches.findById(id);
        if (record == null) throw new BusinessException(404, "BATCH_NOT_FOUND", "导入批次不存在");
        return record;
    }

    // ---------- 预览 ----------

    // ---------- 预览 ----------

    private List<ImportItemVO> previewRow(ImportPreviewRequest request, ImportRow row) {
        int rowNo = rowNumber(row);
        if (row == null) return List.of(ImportItemVO.error(rowNo, "课程行不能为空"));
        Long resourceId = parseResourceId(row.resourceId());
        if (resourceId == null) {
            return List.of(ImportItemVO.error(rowNo, "资源编号不合法"));
        }
        ResourceRecord resource = resources.findById(resourceId);
        if (resource == null) {
            return List.of(ImportItemVO.error(rowNo, "资源不存在（编号 " + row.resourceId() + "）"));
        }
        if (!resource.isEnabled()) {
            return List.of(ImportItemVO.error(rowNo, "资源已停用，不能导入教学占用"));
        }

        List<ExpandedSlot> slots;
        try {
            slots = expand(request, row);
        } catch (ImportException e) {
            return List.of(ImportItemVO.error(rowNo, e.getMessage()));
        }

        List<ImportItemVO> items = new ArrayList<>();
        for (ExpandedSlot slot : slots) {
            String conflict = previewConflict(slot.resourceId(), slot.startAt(), slot.endAt());
            if (conflict != null) {
                items.add(pendingItem(slot, conflict));
            } else {
                items.add(new ImportItemVO(rowNo, Long.toString(slot.resourceId()), slot.resourceName(),
                        TimeFormats.format(slot.startAt()), TimeFormats.format(slot.endAt()), READY, null,
                        slot.sourceText()));
            }
        }
        return items;
    }

    // ---------- 展开 ----------

    private List<ExpandedSlot> expand(ImportPreviewRequest request, ImportRow row) throws ImportException {
        if (row == null) throw new ImportException("课程行不能为空");
        long resourceId = requireResourceId(row.resourceId());
        ResourceRecord resource = resources.findById(resourceId);
        if (resource == null) throw new ImportException("资源不存在");
        if (!resource.isEnabled()) throw new ImportException("资源已停用，不能导入教学占用");
        if (teachingReason(row.note()).length() > 500) throw new ImportException("课程说明不能超过500字符");
        String resourceName = resource.getName();
        List<ExpandedSlot> slots = new ArrayList<>();

        if (!request.weekly()) {
            LocalDate date = parseDate(row.date());
            LocalDateTime start = parseTime(date, row.startTime());
            LocalDateTime end = parseTime(date, row.endTime());
            if (!start.isBefore(end)) throw new ImportException("开始时间必须早于结束时间");
            slots.add(new ExpandedSlot(rowNumber(row), resourceId, resourceName, start, end, row.note(), null));
            return slots;
        }

        ImportConfig config = request.config();
        if (config == null || config.firstWeekStartDate() == null) {
            throw new ImportException("周期课表需要配置第一教学周起始日期");
        }
        Set<Integer> weeks = parseWeeks(row.weeks());
        int weekday = row.weekday() == null ? 0 : row.weekday();
        if (weekday < 1 || weekday > 7) throw new ImportException("星期必须在 1（周一）到 7（周日）之间");
        int periodStart = row.periodStart() == null ? 0 : row.periodStart();
        int periodEnd = row.periodEnd() == null ? 0 : row.periodEnd();
        if (periodStart < 1 || periodEnd < periodStart) throw new ImportException("节次起止编号不合法");
        ImportConfig.Period startPeriod = config.periodAt(periodStart);
        ImportConfig.Period endPeriod = config.periodAt(periodEnd);
        if (startPeriod == null || endPeriod == null) throw new ImportException("节次编号未在节次表中配置");
        LocalDate firstWeek = config.firstWeekStartDate();
        if (firstWeek.getDayOfWeek() != java.time.DayOfWeek.MONDAY)
            throw new ImportException("第一教学周起始日期必须为周一");

        for (int week : weeks) {
            LocalDate date = firstWeek.plusDays((long) (week - 1) * 7 + (weekday - 1));
            LocalDateTime start = parseTime(date, startPeriod.startTime());
            LocalDateTime end = parseTime(date, endPeriod.endTime());
            if (!start.isBefore(end)) throw new ImportException("节次起止时间不合法");
            String sourceText = "第" + week + "周 周" + "一二三四五六日".charAt(weekday - 1)
                    + " 第" + periodStart + "-" + periodEnd + "节";
            slots.add(new ExpandedSlot(rowNumber(row), resourceId, resourceName, start, end, row.note(), sourceText));
        }
        return slots;
    }

    // ---------- 冲突校验 ----------

    private String previewConflict(long resourceId, LocalDateTime start, LocalDateTime end) {
        if (!resources.listActiveReservationsForDate(resourceId, start, end).isEmpty()) {
            return "与有效预约冲突，请先处理受影响预约";
        }
        if (!resources.listBlocksForDate(resourceId, start, end).isEmpty()) {
            return "与已有教学/外部/停用占用重叠";
        }
        return null;
    }

    private String lockedConflict(long resourceId, LocalDateTime start, LocalDateTime end) {
        if (!lifecycle.lockAffected(resourceId, start, end).isEmpty()) {
            return "与有效预约冲突，请先处理受影响预约";
        }
        if (lifecycle.lockOverlappingBlock(resourceId, start, end) != null) {
            return "与已有教学/外部/停用占用重叠";
        }
        return null;
    }

    // ---------- 辅助 ----------

    private ImportItemVO pendingItem(ExpandedSlot slot, String reason) {
        return new ImportItemVO(slot.rowNumber(), Long.toString(slot.resourceId()), slot.resourceName(),
                TimeFormats.format(slot.startAt()), TimeFormats.format(slot.endAt()), PENDING, reason, slot.sourceText());
    }

    private Long parseResourceId(String raw) {
        try {
            long id = Long.parseLong(raw == null ? "" : raw.trim());
            return id > 0 ? id : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private long requireResourceId(String raw) throws ImportException {
        Long id = parseResourceId(raw);
        if (id == null) throw new ImportException("资源编号不合法");
        return id;
    }

    private LocalDate parseDate(String raw) throws ImportException {
        try {
            return LocalDate.parse(raw == null ? "" : raw.trim(), DATE);
        } catch (Exception e) {
            throw new ImportException("日期格式不合法（应为 yyyy-MM-dd）");
        }
    }

    private LocalDateTime parseTime(LocalDate date, String raw) throws ImportException {
        if (raw == null || raw.isBlank()) throw new ImportException("开始/结束时间不能为空");
        String value = raw.trim();
        try {
            if (value.contains("T")) {
                OffsetDateTime parsed = OffsetDateTime.parse(value);
                return TimeFormats.toLocal(parsed);
            }
            return LocalDateTime.of(date, LocalTime.parse(value, HM));
        } catch (java.time.DateTimeException exception) {
            throw new ImportException("时间格式不合法（应为HH:mm或带时区的日期时间）");
        }
    }

    private Set<Integer> parseWeeks(String raw) throws ImportException {
        if (raw == null || raw.isBlank()) throw new ImportException("教学周次不能为空");
        Set<Integer> weeks = new HashSet<>();
        for (String part : raw.split(",")) {
            String segment = part.trim();
            if (segment.isEmpty()) continue;
            String[] range = segment.split("-");
            try {
                if (range.length == 1) {
                    int week = Integer.parseInt(range[0].trim());
                    addWeek(weeks, week);
                } else if (range.length == 2) {
                    int from = Integer.parseInt(range[0].trim());
                    int to = Integer.parseInt(range[1].trim());
                    for (int w = from; w <= to; w++) addWeek(weeks, w);
                } else {
                    throw new ImportException("周次表达式不合法：" + segment);
                }
            } catch (NumberFormatException e) {
                throw new ImportException("周次表达式不合法：" + segment);
            }
        }
        if (weeks.isEmpty()) throw new ImportException("教学周次不能为空");
        return weeks;
    }

    private void addWeek(Set<Integer> weeks, int week) throws ImportException {
        if (week < 1 || week > 30) throw new ImportException("教学周次须在 1 到 30 之间");
        weeks.add(week);
    }

    private int rowNumber(ImportRow row) {
        return row == null || row.rowNumber() == null ? 0 : row.rowNumber();
    }

    private String teachingReason(String note) {
        String trimmed = note == null ? "" : note.trim();
        return trimmed.isEmpty() ? "教学占用（批量导入）" : "教学占用｜" + trimmed;
    }

    private String writeConfig(ImportPreviewRequest request) {
        try {
            return json.writeValueAsString(request.config());
        } catch (Exception e) {
            return null;
        }
    }

    private String auditAfter(ExpandedSlot slot) {
        try {
            return json.writeValueAsString(java.util.Map.of(
                    "resourceId", Long.toString(slot.resourceId()),
                    "resourceName", slot.resourceName(),
                    "startAt", TimeFormats.format(slot.startAt()),
                    "endAt", TimeFormats.format(slot.endAt()),
                    "note", slot.note() == null ? "" : slot.note()));
        } catch (Exception e) {
            return null;
        }
    }

    private static String truncate(String value, int max) {
        if (value == null) return null;
        return value.length() <= max ? value : value.substring(0, max);
    }

    private void requireAdmin() {
        if (!"RESOURCE_ADMIN".equals(users.require().role())) {
            throw new BusinessException(403, "FORBIDDEN", "无权限批量导入课表");
        }
    }

    private static void validateRequest(ImportPreviewRequest request) {
        if (request == null || !("DATE".equalsIgnoreCase(request.importType())
                || "WEEKLY".equalsIgnoreCase(request.importType()))
                || request.fileName() == null || request.fileName().isBlank()) {
            throw new BusinessException(400, "INVALID_ARGUMENT", "请提供DATE/WEEKLY导入类型和源文件名");
        }
    }

    private record ExpandedSlot(int rowNumber, long resourceId, String resourceName,
                                LocalDateTime startAt, LocalDateTime endAt, String note, String sourceText) {
    }

    private static class ImportException extends Exception {
        ImportException(String message) {
            super(message);
        }
    }
}
