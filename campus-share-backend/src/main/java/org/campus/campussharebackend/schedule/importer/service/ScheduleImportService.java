package org.campus.campussharebackend.schedule.importer.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.DateTimeException;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.ResolverStyle;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeSet;
import org.campus.campussharebackend.auth.CurrentUser;
import org.campus.campussharebackend.auth.CurrentUserProvider;
import org.campus.campussharebackend.common.BusinessException;
import org.campus.campussharebackend.common.RequestIdContext;
import org.campus.campussharebackend.common.TimeFormats;
import org.campus.campussharebackend.lifecycle.LifecycleMapper;
import org.campus.campussharebackend.lifecycle.LifecycleMapper.Reservation;
import org.campus.campussharebackend.reservation.vo.CourseConflictDetails;
import org.campus.campussharebackend.resource.entity.BlockRecord;
import org.campus.campussharebackend.resource.entity.ResourceRecord;
import org.campus.campussharebackend.resource.mapper.ResourceMapper;
import org.campus.campussharebackend.schedule.TeachingNotes;
import org.campus.campussharebackend.schedule.importer.dto.ImportConfig;
import org.campus.campussharebackend.schedule.importer.dto.ImportPreviewRequest;
import org.campus.campussharebackend.schedule.importer.dto.ImportRow;
import org.campus.campussharebackend.schedule.importer.mapper.ImportBatchRecord;
import org.campus.campussharebackend.schedule.importer.mapper.ImportBatchRepository;
import org.campus.campussharebackend.schedule.importer.vo.ImportBatchVO;
import org.campus.campussharebackend.schedule.importer.vo.ImportConfirmResultVO;
import org.campus.campussharebackend.schedule.importer.vo.ImportItemVO;
import org.campus.campussharebackend.schedule.importer.vo.ImportItemVO.AffectedReservationVO;
import org.campus.campussharebackend.schedule.importer.vo.ImportPreviewVO;
import org.campus.campussharebackend.schedule.mapper.ScheduleRepository;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ScheduleImportService {
    private static final DateTimeFormatter HM = DateTimeFormatter.ofPattern("HH:mm").withResolverStyle(ResolverStyle.STRICT);
    private static final String COURSE_CONFLICT = "COURSE_CONFLICT";

    private final ScheduleRepository schedules;
    private final ResourceMapper resources;
    private final LifecycleMapper lifecycle;
    private final ImportBatchRepository batches;
    private final CurrentUserProvider users;
    private final ObjectMapper json;
    private final Clock clock;

    public ScheduleImportService(ScheduleRepository schedules, ResourceMapper resources, LifecycleMapper lifecycle,
                                 ImportBatchRepository batches, CurrentUserProvider users, ObjectMapper json,
                                 @Qualifier("lifecycleClock") Clock clock) {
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
        var input = normalize(request);
        Map<Long, ResourceRecord> found = new HashMap<>();
        for (long resourceId : resourceIds(input.rows())) {
            found.put(resourceId, resources.findById(resourceId));
        }
        var expanded = expandBatch(input, found);
        var replacement = expanded.errors().isEmpty() ? replacementFor(expanded.slots()) : Replacement.empty();
        var items = new ArrayList<>(expanded.errors());
        var now = TimeFormats.now(clock);
        for (var slot : expanded.slots()) {
            var reservations = lifecycle.findAffected(slot.resourceId(), slot.startAt(), slot.endAt());
            var existing = replacement.reused().get(slot.key());
            int cancellations = (int) reservations.stream().filter(booking -> canCancel(booking, now)).count();
            String code = cancellations > 0 ? "WILL_CANCEL"
                    : !reservations.isEmpty() ? "RESERVATION_PROTECTED"
                    : existing != null ? "ALREADY_IMPORTED" : "READY";
            items.add(item(slot, "READY", code, bookingSummary(cancellations, reservations.size() - cancellations, true),
                    existing, affected(reservations, now, false)));
        }
        return ImportPreviewVO.of(inFileOrder(items), replacement.removed().size());
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public ImportConfirmResultVO confirm(ImportPreviewRequest request) {
        var admin = requireAdmin();
        var input = normalize(request);
        String key = request.clientRequestId();
        if (key != null && !key.matches("[A-Za-z0-9._:-]{1,100}")) {
            throw new BusinessException(400, "INVALID_ARGUMENT", "clientRequestId 格式不合法");
        }
        // All complete timetable replacements share one catalog lock, including disjoint files.
        if (!Integer.valueOf(1).equals(resources.lockCatalog())) {
            throw new IllegalStateException("Missing resource catalog lock");
        }
        ImportBatchRecord batch = claimBatch(input, admin, key);
        if (batch.getResultJson() != null) {
            return readResult(batch.getResultJson());
        }

        // 老课表中本次省略的资源也必须加锁。预约和时段维护共用资源行锁。
        var lockedIds = new TreeSet<>(resourceIds(input.rows()));
        lockedIds.addAll(schedules.importedTeachingResourceIds());
        Map<Long, ResourceRecord> locked = new HashMap<>();
        for (long resourceId : lockedIds) {
            locked.put(resourceId, resources.lockById(resourceId));
        }

        var expanded = expandBatch(input, locked);
        var items = new ArrayList<>(expanded.errors());
        String requestId = RequestIdContext.get();
        int replacedCount = 0;
        if (expanded.errors().isEmpty()) {
            var replacement = replacementFor(expanded.slots());
            var now = TimeFormats.now(clock);
            for (var block : replacement.removed()) {
                removeTeaching(block, batch, now, requestId);
            }
            replacedCount = replacement.removed().size();
            for (var slot : expanded.slots()) {
                items.add(confirmItem(slot, batch, requestId, replacement.reused()));
            }
        } else {
            for (var slot : expanded.slots()) {
                items.add(item(slot, "PENDING", "BATCH_INVALID", "请修正文件中的错误后重新导入", null, List.of()));
            }
        }

        var result = ImportConfirmResultVO.of(batch.getId(), inFileOrder(items), replacedCount);
        batch.setSuccessCount(result.successCount());
        batch.setErrorCount(result.errorCount());
        batch.setPendingCount(result.pendingCount());
        batch.setConfirmedAt(TimeFormats.now(clock));
        batch.setResultJson(writeJson(result));
        if (batches.finish(batch) != 1) {
            throw new IllegalStateException("Could not persist schedule import results");
        }
        return result;
    }

    @Transactional(readOnly = true)
    public ImportBatchVO findBatch(String batchId) {
        requireAdmin();
        Long id = positiveId(batchId);
        var batch = id == null ? null : batches.findById(id);
        if (batch == null) {
            throw new BusinessException(404, "BATCH_NOT_FOUND", "导入批次不存在");
        }
        return new ImportBatchVO(Long.toString(batch.getId()), batch.getImportType(), batch.getFileName(),
                batch.getConfigJson(), Long.toString(batch.getOperatorId()), batch.getOperatorName(), batch.getStatus(),
                batch.getSuccessCount(), batch.getErrorCount(), batch.getPendingCount(),
                TimeFormats.format(batch.getCreatedAt()), TimeFormats.format(batch.getConfirmedAt()),
                batch.getResultJson() == null ? null : readResult(batch.getResultJson()));
    }

    private ImportBatchRecord claimBatch(ImportPreviewRequest input, CurrentUser admin, String key) {
        var batch = new ImportBatchRecord();
        batch.setImportType(input.importType());
        batch.setFileName(input.fileName());
        batch.setConfigJson(writeJson(input.config()));
        batch.setOperatorId(admin.userId());
        batch.setOperatorName(admin.displayName());
        batch.setCreatedAt(TimeFormats.now(clock));
        batch.setClientRequestId(key);
        if (key != null) {
            batch.setRequestHash(fingerprint(input));
        }
        batches.claim(batch);
        if (key == null) return batch;

        var stored = batches.lockByRequestId(admin.userId(), key);
        if (stored == null) throw new IllegalStateException("Missing claimed schedule import batch");
        if (!batch.getRequestHash().equals(stored.getRequestHash())) {
            throw new BusinessException(409, "IDEMPOTENCY_CONFLICT", "同一导入提交编号已用于其他课表内容，请重新预览后提交");
        }
        return stored;
    }

    private ImportItemVO confirmItem(ExpandedSlot slot, ImportBatchRecord batch, String requestId,
                                     Map<TeachingKey, BlockRecord> installed) {
        var reservations = lifecycle.lockAffected(slot.resourceId(), slot.startAt(), slot.endAt());
        var now = TimeFormats.now(clock);
        var block = installed.get(slot.key());
        boolean reused = block != null;
        if (!reused) {
            block = writeTeaching(slot, batch, now, requestId);
            installed.put(slot.key(), block);
        }
        int cancellations = 0;
        for (var reservation : reservations) {
            if (!canCancel(reservation, now)) continue;
            if (lifecycle.cancel(reservation.id(), COURSE_CONFLICT, now) != 1) {
                throw new IllegalStateException("Could not cancel locked course conflict");
            }
            cancellations++;
            var details = new CourseConflictDetails(Long.toString(slot.resourceId()), slot.resourceName(),
                    TimeFormats.format(reservation.startAt()), TimeFormats.format(reservation.endAt()),
                    TimeFormats.format(slot.startAt()), TimeFormats.format(slot.endAt()), Long.toString(block.getId()),
                    Long.toString(batch.getId()), batch.getFileName(), batch.getImportType(), slot.rowNumber(),
                    slot.sourceText(), slot.note());
            lifecycle.insertCourseConflictEvent(reservation.id(), batch.getOperatorId(), now, requestId, writeJson(details));
        }
        String reason = reused ? "已复用相同的教学占用" : "教学占用已生效";
        String summary = bookingSummary(cancellations, reservations.size() - cancellations, false);
        return item(slot, "SUCCESS", reused ? "ALREADY_IMPORTED" : "IMPORTED",
                summary == null ? reason : reason + "。" + summary, block, affected(reservations, now, true));
    }

    private BlockRecord writeTeaching(ExpandedSlot slot, ImportBatchRecord batch, LocalDateTime now, String requestId) {
        var block = new BlockRecord();
        block.setResourceId(slot.resourceId());
        block.setBlockType("TEACHING");
        block.setStartAt(slot.startAt());
        block.setEndAt(slot.endAt());
        block.setReason(teachingReason(slot.note()));
        block.setSourceBatchId(batch.getId());
        if (schedules.insertTeachingBlock(block) != 1) {
            throw new IllegalStateException("Could not insert teaching block");
        }
        String audit = writeJson(Map.of("resourceId", Long.toString(slot.resourceId()),
                "resourceName", slot.resourceName(), "startAt", TimeFormats.format(slot.startAt()),
                "endAt", TimeFormats.format(slot.endAt()), "note", slot.note(),
                "batchId", Long.toString(batch.getId()), "fileName", batch.getFileName(), "rowNumber", slot.rowNumber()));
        schedules.audit(slot.resourceId(), "TEACHING", block.getId(), "CREATE", batch.getOperatorId(),
                now, requestId, null, audit);
        return block;
    }

    private void removeTeaching(BlockRecord block, ImportBatchRecord batch, LocalDateTime now, String requestId) {
        if (schedules.deleteTeachingBlock(block.getId()) != 1) {
            throw new IllegalStateException("Could not replace previous teaching block");
        }
        schedules.audit(block.getResourceId(), "TEACHING", block.getId(), "DELETE", batch.getOperatorId(),
                now, requestId, writeJson(block), writeJson(Map.of("replacementBatchId", batch.getId().toString())));
    }

    private Replacement replacementFor(List<ExpandedSlot> slots) {
        var keys = slots.stream().map(ExpandedSlot::key).collect(java.util.stream.Collectors.toSet());
        var reused = new HashMap<TeachingKey, BlockRecord>();
        var removed = new LinkedHashMap<Long, BlockRecord>();
        for (var block : schedules.importedTeaching()) {
            var key = new TeachingKey(block.getResourceId(), block.getStartAt(), block.getEndAt(),
                    TeachingNotes.content(block.getReason(), block.getSourceBatchId()));
            if (!keys.contains(key) || reused.putIfAbsent(key, block) != null) {
                removed.put(block.getId(), block);
            }
        }
        for (var key : keys) {
            for (var block : resources.listBlocksForDate(key.resourceId(), key.startAt(), key.endAt())) {
                if ("TEACHING".equals(block.getBlockType()) && block.getSourceBatchId() == null) {
                    removed.putIfAbsent(block.getId(), block);
                }
            }
        }
        return new Replacement(reused, List.copyOf(removed.values()));
    }

    private static boolean canCancel(Reservation booking, LocalDateTime now) {
        return ("RESERVED".equals(booking.status()) || "PENDING_APPROVAL".equals(booking.status()))
                && booking.checkInAt() == null && booking.startAt().isAfter(now);
    }

    private static String bookingSummary(int cancellations, int protectedCount, boolean preview) {
        var parts = new ArrayList<String>(2);
        if (cancellations > 0) parts.add((preview ? "将取消 " : "已取消 ") + cancellations + " 条尚未开始且未签到的预约");
        if (protectedCount > 0) parts.add("有 " + protectedCount + " 条已开始或已签到的预约需要人工协调");
        return parts.isEmpty() ? null : String.join("。", parts);
    }

    private static List<AffectedReservationVO> affected(List<Reservation> reservations, LocalDateTime now, boolean confirmed) {
        return reservations.stream().map(booking -> {
            boolean cancellable = canCancel(booking, now);
            return new AffectedReservationVO(Long.toString(booking.id()), TimeFormats.format(booking.startAt()),
                    TimeFormats.format(booking.endAt()), confirmed && cancellable ? "CANCELLED" : booking.status(),
                    !confirmed && cancellable);
        }).toList();
    }

    private ImportItemVO item(ExpandedSlot slot, String status, String code, String reason, Long scheduleId,
                              Long sourceBatchId, List<AffectedReservationVO> affected) {
        return new ImportItemVO(slot.rowNumber(), Long.toString(slot.resourceId()), slot.resourceName(),
                TimeFormats.format(slot.startAt()), TimeFormats.format(slot.endAt()), status, reason, slot.sourceText(),
                code, slot.note(), scheduleId == null ? null : scheduleId.toString(),
                sourceBatchId == null ? null : sourceBatchId.toString(), affected);
    }

    private ImportItemVO item(ExpandedSlot slot, String status, String code, String reason, BlockRecord block,
                              List<AffectedReservationVO> affected) {
        return item(slot, status, code, reason, block == null ? null : block.getId(),
                block == null ? null : block.getSourceBatchId(), affected);
    }

    private ImportItemVO errorItem(ImportRow row, ImportException exception) {
        return new ImportItemVO(rowNumber(row), row == null ? null : row.resourceId(), null, null, null,
                "ERROR", exception.getMessage(), null, "INVALID_ROW", null, null, null, List.of());
    }

    private ExpandedBatch expandBatch(ImportPreviewRequest input, Map<Long, ResourceRecord> resourcesById) {
        var slots = new ArrayList<ExpandedSlot>();
        var errors = new ArrayList<ImportItemVO>();
        for (var row : input.rows()) {
            try {
                slots.addAll(expand(input, row, resourcesById));
            } catch (ImportException exception) {
                errors.add(errorItem(row, exception));
            }
        }
        var sorted = slots.stream().sorted(Comparator.comparingLong(ExpandedSlot::resourceId)
                .thenComparing(ExpandedSlot::startAt).thenComparing(ExpandedSlot::endAt)).toList();
        var overlaps = new java.util.HashSet<TeachingKey>();
        var seen = new java.util.HashSet<TeachingKey>();
        ExpandedSlot previous = null;
        for (var slot : sorted) {
            if (!seen.add(slot.key())) continue;
            if (resources.listBlocksForDate(slot.resourceId(), slot.startAt(), slot.endAt()).stream()
                    .anyMatch(b -> java.util.Set.of("EXAM", "ACTIVITY", "OTHER").contains(b.getBlockType()))) {
                overlaps.add(slot.key());
                errors.add(item(slot, "ERROR", "OCCUPANCY_CONFLICT", "课程与考试、活动或其他占用重叠", null, List.of()));
                continue;
            }
            if (previous != null && previous.resourceId() == slot.resourceId() && slot.startAt().isBefore(previous.endAt())) {
                overlaps.add(slot.key());
                errors.add(item(slot, "ERROR", "FILE_OVERLAP", "本文件内与第 " + previous.rowNumber() + " 行课程重叠",
                        null, List.of()));
                if (!slot.endAt().isAfter(previous.endAt())) continue;
            }
            previous = slot;
        }
        return new ExpandedBatch(slots.stream().filter(slot -> !overlaps.contains(slot.key())).toList(), errors);
    }

    private static List<ImportItemVO> inFileOrder(List<ImportItemVO> items) {
        return items.stream().sorted(Comparator.comparingInt(ImportItemVO::rowNumber)).toList();
    }

    private List<ExpandedSlot> expand(ImportPreviewRequest request, ImportRow row, Map<Long, ResourceRecord> found)
            throws ImportException {
        if (row == null) throw new ImportException("课程行不能为空");
        Long resourceId = positiveId(row.resourceId());
        if (resourceId == null) throw new ImportException("资源编号不合法");
        var resource = found.get(resourceId);
        if (resource == null) throw new ImportException("资源不存在（编号 " + resourceId + "）");
        if (!resource.isEnabled()) throw new ImportException("资源已停用，不能导入教学占用");
        String note = row.note() == null ? "" : row.note().strip();
        if (teachingReason(note).length() > 500) throw new ImportException("课程说明过长");

        if (!request.weekly()) {
            try {
                LocalDate date = LocalDate.parse(row.date() == null ? "" : row.date().strip());
                return List.of(slot(row, resource, parseTime(date, row.startTime()), parseTime(date, row.endTime()), note, null));
            } catch (DateTimeException exception) {
                throw new ImportException("日期或时间不合法，请填写 yyyy-MM-dd 和 HH:mm（或带时区的时间）");
            }
        }

        ImportConfig config = request.config();
        if (config == null || config.firstWeekStartDate() == null) {
            throw new ImportException("周期课表需要配置第一教学周起始日期");
        }
        if (config.firstWeekStartDate().getDayOfWeek() != DayOfWeek.MONDAY) {
            throw new ImportException("第一教学周起始日期必须为周一");
        }
        int weekday = row.weekday() == null ? 0 : row.weekday();
        if (weekday < 1 || weekday > 7) throw new ImportException("星期须在 1 到 7 之间");
        int from = row.periodStart() == null ? 0 : row.periodStart();
        int to = row.periodEnd() == null ? 0 : row.periodEnd();
        var startPeriod = config.periodAt(from);
        var endPeriod = config.periodAt(to);
        if (from < 1 || from > to || startPeriod == null || endPeriod == null) {
            throw new ImportException("起止节次未配置或顺序不合法");
        }
        List<ExpandedSlot> slots = new ArrayList<>();
        try {
            var start = parsePeriodTime(startPeriod.startTime());
            var end = parsePeriodTime(endPeriod.endTime());
            for (int week : parseWeeks(row.weeks())) {
                LocalDate date = config.firstWeekStartDate().plusDays((week - 1L) * 7 + weekday - 1);
                String source = "第" + week + "周 周" + "一二三四五六日".charAt(weekday - 1) + " 第" + from + "–" + to + "节";
                slots.add(slot(row, resource, date.atTime(start), date.atTime(end), note, source));
            }
        } catch (DateTimeException exception) {
            throw new ImportException("教学周日期或节次时间不合法");
        }
        return slots;
    }

    private ExpandedSlot slot(ImportRow row, ResourceRecord resource, LocalDateTime start, LocalDateTime end,
                              String note, String source) throws ImportException {
        if (!start.isBefore(end)) throw new ImportException("开始时间必须早于结束时间");
        if (start.getYear() < 1000 || end.getYear() > 9999) throw new ImportException("课程日期超出数据库支持范围");
        return new ExpandedSlot(rowNumber(row), resource.getId(), resource.getName(), start, end, note, source);
    }

    private LocalDateTime parseTime(LocalDate date, String raw) throws ImportException {
        if (raw == null || raw.isBlank()) throw new ImportException("开始和结束时间不能为空");
        String value = raw.strip();
        return value.contains("T") ? TimeFormats.toLocal(OffsetDateTime.parse(value))
                : LocalDateTime.of(date, LocalTime.parse(value, HM));
    }

    private LocalTime parsePeriodTime(String raw) throws ImportException {
        if (raw == null || raw.isBlank()) throw new ImportException("节次起止时间不能为空");
        return LocalTime.parse(raw.strip(), HM);
    }

    private TreeSet<Integer> parseWeeks(String raw) throws ImportException {
        if (raw == null || raw.isBlank()) throw new ImportException("教学周次不能为空");
        var weeks = new TreeSet<Integer>();
        for (String segment : raw.split(",", -1)) {
            String[] range = segment.strip().split("-", -1);
            try {
                int first = Integer.parseInt(range[0].strip());
                int last = range.length == 2 ? Integer.parseInt(range[1].strip()) : first;
                if (range.length > 2 || first < 1 || last > 30 || first > last) throw new NumberFormatException();
                for (int week = first; week <= last; week++) weeks.add(week);
            } catch (NumberFormatException exception) {
                throw new ImportException("周次表达式不合法，请填写 1 到 30 的单周或范围");
            }
        }
        return weeks;
    }

    private List<Long> resourceIds(List<ImportRow> rows) {
        var ids = new TreeSet<Long>();
        for (var row : rows) {
            Long id = row == null ? null : positiveId(row.resourceId());
            if (id != null) ids.add(id);
        }
        return List.copyOf(ids);
    }

    private static Long positiveId(String raw) {
        try {
            long id = Long.parseLong(raw == null ? "" : raw.strip());
            return id > 0 ? id : null;
        } catch (NumberFormatException exception) {
            return null;
        }
    }

    private static int rowNumber(ImportRow row) {
        return row == null || row.rowNumber() == null ? 0 : row.rowNumber();
    }

    private static String teachingReason(String note) {
        return TeachingNotes.stored(note);
    }

    private ImportPreviewRequest normalize(ImportPreviewRequest request) {
        if (request == null || !("DATE".equalsIgnoreCase(request.importType())
                || "WEEKLY".equalsIgnoreCase(request.importType()))
                || request.fileName() == null || request.fileName().isBlank()
                || request.rows() == null || request.rows().isEmpty()) {
            throw new BusinessException(400, "INVALID_ARGUMENT", "请提供导入类型、源文件名和至少一行课表记录");
        }
        String type = request.importType().toUpperCase(Locale.ROOT);
        String name = request.fileName().strip();
        if (name.codePointCount(0, name.length()) > 255) name = name.substring(0, name.offsetByCodePoints(0, 255));
        return new ImportPreviewRequest(type, name, "WEEKLY".equals(type) ? request.config() : null,
                request.rows(), null);
    }

    private String fingerprint(ImportPreviewRequest input) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(writeJson(input).getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException(exception);
        }
    }

    private String writeJson(Object value) {
        try {
            return value == null ? null : json.writeValueAsString(value);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Could not serialize schedule import audit data", exception);
        }
    }

    private ImportConfirmResultVO readResult(String result) {
        try {
            return json.readValue(result, ImportConfirmResultVO.class);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Could not read stored schedule import result", exception);
        }
    }

    private CurrentUser requireAdmin() {
        var current = users.require();
        if (!"RESOURCE_ADMIN".equals(current.role())) {
            throw new BusinessException(403, "FORBIDDEN", "无权限批量导入课表");
        }
        return current;
    }

    private record ExpandedSlot(int rowNumber, long resourceId, String resourceName,
                                LocalDateTime startAt, LocalDateTime endAt, String note, String sourceText) {
        private TeachingKey key() {
            return new TeachingKey(resourceId, startAt, endAt, note);
        }
    }

    private record TeachingKey(long resourceId, LocalDateTime startAt, LocalDateTime endAt, String note) {}

    private record ExpandedBatch(List<ExpandedSlot> slots, List<ImportItemVO> errors) {}

    private record Replacement(Map<TeachingKey, BlockRecord> reused, List<BlockRecord> removed) {
        private static Replacement empty() {
            return new Replacement(Map.of(), List.of());
        }
    }

    private static class ImportException extends Exception {
        ImportException(String message) { super(message); }
    }
}
