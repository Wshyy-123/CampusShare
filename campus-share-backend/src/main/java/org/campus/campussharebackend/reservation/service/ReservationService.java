package org.campus.campussharebackend.reservation.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.campus.campussharebackend.auth.CurrentUser;
import org.campus.campussharebackend.auth.CurrentUserProvider;
import org.campus.campussharebackend.common.BusinessException;
import org.campus.campussharebackend.common.PageResponse;
import org.campus.campussharebackend.common.RequestIdContext;
import org.campus.campussharebackend.common.TimeFormats;
import org.campus.campussharebackend.lifecycle.ResourceAvailabilityGuard;
import org.campus.campussharebackend.lifecycle.SeatArrivalDeadline;
import org.campus.campussharebackend.reservation.dto.CreateReservationRequest;
import org.campus.campussharebackend.reservation.entity.AdminReservationRow;
import org.campus.campussharebackend.reservation.entity.ReservationRecord;
import org.campus.campussharebackend.reservation.entity.ReservationRow;
import org.campus.campussharebackend.reservation.mapper.ReservationRepository;
import org.campus.campussharebackend.reservation.vo.AdminReservationVO;
import org.campus.campussharebackend.reservation.vo.CourseConflictDetails;
import org.campus.campussharebackend.reservation.vo.ReservationVO;
import org.campus.campussharebackend.resource.entity.ResourceRecord;
import org.campus.campussharebackend.resource.mapper.ResourceMapper;
import java.time.Clock;
import org.campus.campussharebackend.resource.service.AvailabilityCalculator;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Set;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ReservationService {

    private static final Set<String> ALLOWED_STATUSES =
            Set.of("RESERVED", "CHECKED_IN", "COMPLETED", "CANCELLED");
    private static final int MAX_PAGE_SIZE = 100;

    private final ReservationRepository reservationMapper;
    private final ResourceMapper resourceMapper;
    private final ResourceAvailabilityGuard availabilityGuard;
    private final CurrentUserProvider currentUserProvider;
    private final Clock clock;
    private final ObjectMapper json;
    private final LibrarySpaces spaces;

    public ReservationService(ReservationRepository reservationMapper,
                              ResourceMapper resourceMapper,
                              ResourceAvailabilityGuard availabilityGuard,
                              CurrentUserProvider currentUserProvider,
                              @Qualifier("lifecycleClock") Clock clock, ObjectMapper json, LibrarySpaces spaces) {
        this.spaces=spaces;
        this.reservationMapper = reservationMapper;
        this.resourceMapper = resourceMapper;
        this.availabilityGuard = availabilityGuard;
        this.currentUserProvider = currentUserProvider;
        this.clock = clock;
        this.json = json;
    }

    public record CreateResult(ReservationVO reservation, boolean created) {
    }

    public record Dashboard(List<ReservationVO> recent, List<ReservationVO> today, int completed,
                            List<ReservationRepository.Incident> incidents) {}

    @Transactional(readOnly = true)
    public Dashboard dashboard() {
        var user = currentUserProvider.require();
        if ("RESOURCE_ADMIN".equals(user.role())) throw new BusinessException(403, "FORBIDDEN", "管理员无个人首页");
        long id = user.userId();
        var now = TimeFormats.now(clock);
        var day = now.toLocalDate().atStartOfDay();
        var since = day.minusDays(29);
        return new Dashboard(reservationMapper.personal(id, "recent", null, null, null).stream().map(this::toVO).toList(),
                reservationMapper.personal(id, "today", day, day.plusDays(1), null).stream().map(this::toVO).toList(),
                reservationMapper.completed(id, since, now), reservationMapper.incidents(id, since, now));
    }

    // Serialize creates for the same account before looking up its existing bookings.
    @Transactional(isolation = org.springframework.transaction.annotation.Isolation.READ_COMMITTED)
    public CreateResult create(CreateReservationRequest request) {
        CurrentUser user = currentUserProvider.require();
        if ("RESOURCE_ADMIN".equals(user.role())) {
            throw new BusinessException(403, "FORBIDDEN", "管理员账号不能创建预约");
        }
        long resourceId = parseResourceId(request.resourceId());
        LocalDateTime start = TimeFormats.toLocal(request.startTime());
        LocalDateTime end = TimeFormats.toLocal(request.endTime());
        if (!start.isBefore(end)) {
            throw new BusinessException(400, "INVALID_ARGUMENT", "开始时间必须早于结束时间");
        }

        reservationMapper.lockOwner(user.userId());
        var seat = "LIBRARY_SEAT".equals(requireResource(resourceId).getResourceType());
        var date = start.toLocalDate();
        boolean daily = seat && start.equals(date.atStartOfDay()) && end.equals(start.plusDays(1));
        ReservationRecord existing = reservationMapper.findByUserAndClientRequestId(
                user.userId(), request.clientRequestId());
        if (existing != null) {
            if (!daily || existing.getResourceId() != resourceId || !existing.getStartAt().toLocalDate().equals(date))
                assertSameRequest(existing, resourceId, start, end);
            return new CreateResult(toVO(existing, requireResource(resourceId)), false);
        }

        // XIA-11/14 的共享检查：在同一事务内先锁 resource 行，检查启用状态和重叠阻塞安排。
        var requestedAt = TimeFormats.now(clock);
        if (seat) {
            var today = requestedAt.toLocalDate();
            if (requestedAt.getHour() < 7 || date.isBefore(today) || date.isAfter(today.plusDays(1)))
                throw new BusinessException(400, "SEAT_DATE", "每日 07:00 起可预约今天或明天的座位");
            if (!daily) throw new BusinessException(400, "SEAT_DAY_REQUIRED", "图书馆请按日期预约，不支持自选小时段");
            var openings = resourceMapper.listOpeningsForDate(resourceId, start, end);
            var first = openings.stream().map(o -> o.getStartAt()).min(LocalDateTime::compareTo)
                    .orElseThrow(() -> new BusinessException(409, "RESOURCE_UNAVAILABLE", "该日未开放"));
            var last = openings.stream().map(o -> o.getEndAt()).max(LocalDateTime::compareTo).orElseThrow();
            if (first.isAfter(start)) start = first;
            if (requestedAt.isAfter(start)) start = requestedAt;
            if (last.isBefore(end)) end = last;
            if (!start.isBefore(end) || start.isAfter(SeatArrivalDeadline.deadline(requestedAt, start)))
                throw new BusinessException(409, "RESOURCE_UNAVAILABLE", "当天已闭馆或开放时间晚于签到期限");
        }
        availabilityGuard.assertNotBlocked(resourceId, start, end);

        // 并发重复提交时，第一个请求可能在上面的资源锁释放前刚刚提交；
        // 拿到资源锁后必须用锁定读重新读取同一 clientRequestId。
        // MySQL REPEATABLE READ 下普通 SELECT 可能仍使用等待锁之前的旧快照，不能用于这一步。
        ReservationRecord afterLock = reservationMapper.lockByUserAndClientRequestId(
                user.userId(), request.clientRequestId());
        if (afterLock != null) {
            assertSameRequest(afterLock, resourceId, start, end);
            return new CreateResult(toVO(afterLock, requireResource(resourceId)), false);
        }

        ResourceRecord resource = requireResource(resourceId);
        LocalDateTime now = TimeFormats.now(clock);
        if (seat != "LIBRARY_SEAT".equals(resource.getResourceType())
                || (seat && (!end.isAfter(now) || !now.toLocalDate().equals(requestedAt.toLocalDate())))) throw new BusinessException(409, "RESOURCE_UNAVAILABLE", "座位状态变化，请重新选择");
        if (!seat && start.isBefore(now)) {
            throw new BusinessException(400, "INVALID_ARGUMENT", "不能预约已经开始的时段");
        }
        boolean multi = LibrarySpaces.supports(resource.getResourceType());
        if (!multi && !seat && (!start.toLocalDate().equals(now.toLocalDate())
                || end.isAfter(now.toLocalDate().plusDays(1).atStartOfDay()))) {
            throw new BusinessException(400, "SAME_DAY_ONLY", "当前仅支持当天预约，不支持提前或跨天预约");
        }
        if (!resource.isEnabled()) {
            throw new BusinessException(409, "RESOURCE_UNAVAILABLE", "资源已停用");
        }
        if (!AvailabilityCalculator.covers(resourceMapper.lockOpenings(resourceId, start, end), start, end)) {
            throw new BusinessException(409, "RESOURCE_UNAVAILABLE", "该时段不在资源开放安排内");
        }
        List<ReservationRecord> conflicts = reservationMapper.lockConflicts(resourceId, start, end);
        if (!conflicts.isEmpty()) {
            throw new BusinessException(409, "RESERVATION_CONFLICT", "该时段已被其他预约占用");
        }

        var overlaps = reservationMapper.personal(user.userId(), "overlap", start, end, resourceId);
        if (!overlaps.isEmpty()) {
            var key = user.userId() + "/" + resourceId + "/" + (seat ? date : start) + "/" + end + "/" + request.clientRequestId()
                    + "/" + overlaps.stream().map(ReservationRow::getId).toList();
            String token = java.util.UUID.nameUUIDFromBytes(key.getBytes(java.nio.charset.StandardCharsets.UTF_8)).toString();
            if (!token.equals(request.overlapConfirmation())) {
                var message = new StringBuilder("以下预约与本次时间重叠：");
                for (var row : overlaps) message.append("\n").append(row.getResourceName()).append("  ")
                        .append(row.getStartAt().toLocalTime()).append("–").append(row.getEndAt().toLocalTime());
                throw new OverlapWarning(token, message.toString());
            }
        }
        var application = multi ? spaces.validate(user.userId(),resource.getResourceType(),request,start,end,now) : null;
        ReservationRecord record = new ReservationRecord();
        record.setUserId(user.userId());
        record.setResourceId(resourceId);
        record.setClientRequestId(request.clientRequestId());
        record.setStartAt(start);
        record.setEndAt(end);
        record.setAcceptedAt(now);
        record.setArrivalDeadline(arrivalDeadline(resource.getResourceType(), start, now));
        if (seat && end.isBefore(record.getArrivalDeadline())) record.setArrivalDeadline(end);
        boolean inside = seat && date.equals(now.toLocalDate()) && LibraryGate.inside(user.userId(), now);
        record.setStatus(inside ? "CHECKED_IN" : "RESERVED");
        record.setCreatedAt(now);
        record.setUpdatedAt(now);

        try {
            reservationMapper.insert(record);
        } catch (DuplicateKeyException exception) {
            ReservationRecord duplicate = reservationMapper.lockByUserAndClientRequestId(
                    user.userId(), request.clientRequestId());
            if (duplicate == null) {
                throw exception;
            }
            assertSameRequest(duplicate, resourceId, start, end);
            return new CreateResult(toVO(duplicate, resource), false);
        }

        if(application!=null) spaces.save(record.getId(),application);
        reservationMapper.insertEvent(record.getId(), "CREATED", user.userId(), now,
                RequestIdContext.get(), "创建预约");
        if (inside) {
            reservationMapper.autoEnter(record.getId(), now);
            record.setCheckInAt(now);
            reservationMapper.insertEvent(record.getId(), "CHECKED_IN", user.userId(), now,
                    RequestIdContext.get(), "LIBRARY_AUTO_ENTRY");
        }
        return new CreateResult(toVO(record, resource), true);
    }

    @Transactional(readOnly = true)
    public PageResponse<ReservationVO> mine(String status, OffsetDateTime from, OffsetDateTime to,
                                            int page, int size) {
        CurrentUser user = currentUserProvider.require();
        if (page < 1) {
            throw new BusinessException(400, "INVALID_ARGUMENT", "page 必须从1开始");
        }
        if (size < 1 || size > MAX_PAGE_SIZE) {
            throw new BusinessException(400, "INVALID_ARGUMENT", "size 必须在1到100之间");
        }
        String normalizedStatus = normalizeStatus(status);
        LocalDateTime fromLocal = from == null ? null : TimeFormats.toLocal(from);
        LocalDateTime toLocal = to == null ? null : TimeFormats.toLocal(to);
        if (fromLocal != null && toLocal != null && !fromLocal.isBefore(toLocal)) {
            throw new BusinessException(400, "INVALID_ARGUMENT", "开始筛选时间必须早于结束筛选时间");
        }

        long total = reservationMapper.countMine(user.userId(), normalizedStatus, fromLocal, toLocal);
        long offset = (long) (page - 1) * size;
        if (offset >= total) return new PageResponse<>(List.of(), total, page, size);
        List<ReservationVO> items = reservationMapper
                .listMine(user.userId(), normalizedStatus, fromLocal, toLocal, offset, size)
                .stream().map(this::toVO).toList();
        return new PageResponse<>(items, total, page, size);
    }

    @Transactional(readOnly = true)
    public PageResponse<AdminReservationVO> adminList(String location, LocalDate date, String status,
                                                      int page, int size) {
        CurrentUser user = currentUserProvider.require();
        if (!"RESOURCE_ADMIN".equals(user.role())) {
            throw new BusinessException(403, "FORBIDDEN", "无权限查询预约总览");
        }
        if (page < 1) {
            throw new BusinessException(400, "INVALID_ARGUMENT", "page 必须从1开始");
        }
        if (size < 1 || size > MAX_PAGE_SIZE) {
            throw new BusinessException(400, "INVALID_ARGUMENT", "size 必须在1到100之间");
        }
        String normalizedStatus = normalizeStatus(status);
        String normalizedLocation = location == null || location.isBlank() ? null : location.trim();
        LocalDateTime from = date == null ? null : date.atStartOfDay();
        LocalDateTime to = date == null ? null : date.plusDays(1).atStartOfDay();
        long total = reservationMapper.countAdmin(normalizedLocation, from, to, normalizedStatus);
        long offset = (long) (page - 1) * size;
        if (offset >= total) return new PageResponse<>(List.of(), total, page, size);
        List<AdminReservationVO> items = reservationMapper
                .listAdmin(normalizedLocation, from, to, normalizedStatus, offset, size)
                .stream().map(this::toAdminVO).toList();
        return new PageResponse<>(items, total, page, size);
    }

    /**
     * XIA-36/38：导出预约记录，筛选条件与 adminList 完全一致，但不分页。
     */
    @Transactional(readOnly = true)
    public List<AdminReservationVO> adminExport(String location, LocalDate date, String status) {
        CurrentUser user = currentUserProvider.require();
        if (!"RESOURCE_ADMIN".equals(user.role())) {
            throw new BusinessException(403, "FORBIDDEN", "无权限导出预约记录");
        }
        String normalizedStatus = normalizeStatus(status);
        String normalizedLocation = location == null || location.isBlank() ? null : location.trim();
        LocalDateTime from = date == null ? null : date.atStartOfDay();
        LocalDateTime to = date == null ? null : date.plusDays(1).atStartOfDay();
        return reservationMapper.listAdminForExport(normalizedLocation, from, to, normalizedStatus)
                .stream().map(this::toAdminVO).toList();
    }

    @Transactional(readOnly = true)
    public ReservationVO detail(long reservationId) {
        CurrentUser user = currentUserProvider.require();
        if (reservationId <= 0) {
            throw new BusinessException(404, "RESERVATION_NOT_FOUND", "预约不存在或无权查看");
        }
        ReservationRow row = reservationMapper.findDetail(reservationId, user.userId());
        if (row == null) {
            // 不区分“不存在”和“不属于本人”，避免泄露他人预约是否存在。
            throw new BusinessException(404, "RESERVATION_NOT_FOUND", "预约不存在或无权查看");
        }
        return toVO(row);
    }

    private ResourceRecord requireResource(long resourceId) {
        ResourceRecord resource = resourceMapper.findById(resourceId);
        if (resource == null) {
            throw new BusinessException(404, "RESOURCE_NOT_FOUND", "资源不存在");
        }
        return resource;
    }

    private static long parseResourceId(String value) {
        try {
            long resourceId = Long.parseLong(value);
            if (resourceId <= 0) {
                throw new NumberFormatException();
            }
            return resourceId;
        } catch (NumberFormatException exception) {
            throw new BusinessException(400, "INVALID_ARGUMENT", "resourceId 不合法");
        }
    }

    private static void assertSameRequest(ReservationRecord existing, long resourceId,
                                          LocalDateTime start, LocalDateTime end) {
        boolean same = existing.getResourceId() == resourceId
                && existing.getStartAt().equals(start)
                && existing.getEndAt().equals(end);
        if (!same) {
            throw new BusinessException(409, "IDEMPOTENCY_CONFLICT",
                    "同一 clientRequestId 已对应不同的预约参数");
        }
    }

    private static String normalizeStatus(String status) {
        if (status == null || status.isBlank()) {
            return null;
        }
        String normalized = status.trim().toUpperCase();
        if (!ALLOWED_STATUSES.contains(normalized)) {
            throw new BusinessException(400, "INVALID_ARGUMENT", "status 取值不合法");
        }
        return normalized;
    }

    private static LocalDateTime arrivalDeadline(String resourceType, LocalDateTime start,
                                                 LocalDateTime acceptedAt) {
        if ("LIBRARY_SEAT".equals(resourceType)) {
            return SeatArrivalDeadline.deadline(acceptedAt, start);
        }
        if (LibrarySpaces.supports(resourceType)) return start.plusMinutes(15);
        if ("DISCUSSION_ROOM".equals(resourceType)) return null;
        if (Set.of("CLASSROOM", "BADMINTON", "TABLE_TENNIS", "TENNIS").contains(resourceType)) return start.plusMinutes(15);
        throw new BusinessException(400, "INVALID_ARGUMENT", "该资源类型尚不支持预约");
    }

    private ReservationVO toVO(ReservationRow row) {
        return new ReservationVO(
                Long.toString(row.getId()),
                Long.toString(row.getResourceId()),
                row.getResourceName(),
                row.getResourceType(),
                row.getLocation(),
                row.getUnitLabel(),
                TimeFormats.format(row.getStartAt()),
                TimeFormats.format(row.getEndAt()),
                row.getStatus(),
                TimeFormats.format(row.getAcceptedAt()),
                TimeFormats.format(row.getArrivalDeadline()),
                TimeFormats.format(row.getCheckInAt()),
                TimeFormats.format(row.getCheckOutAt()),
                row.getCancelReason(),
                TimeFormats.format(row.getCreatedAt()),
                readCourseConflict(row.getCourseConflictJson()));
    }

    private AdminReservationVO toAdminVO(AdminReservationRow row) {
        return new AdminReservationVO(
                Long.toString(row.getId()),
                Long.toString(row.getResourceId()),
                row.getResourceName(),
                row.getResourceType(),
                row.getLocation(),
                row.getUnitLabel(),
                row.getUserAccount(),
                row.getUserDisplayName(),
                TimeFormats.format(row.getStartAt()),
                TimeFormats.format(row.getEndAt()),
                row.getStatus(),
                TimeFormats.format(row.getCreatedAt()),
                TimeFormats.format(row.getArrivalDeadline()),
                row.getCancelReason()
        );
    }

    private ReservationVO toVO(ReservationRecord record, ResourceRecord resource) {
        return new ReservationVO(
                Long.toString(record.getId()),
                Long.toString(record.getResourceId()),
                resource.getName(),
                resource.getResourceType(),
                resource.getLocation(),
                resource.getUnitLabel(),
                TimeFormats.format(record.getStartAt()),
                TimeFormats.format(record.getEndAt()),
                record.getStatus(),
                TimeFormats.format(record.getAcceptedAt()),
                TimeFormats.format(record.getArrivalDeadline()),
                TimeFormats.format(record.getCheckInAt()),
                TimeFormats.format(record.getCheckOutAt()),
                record.getCancelReason(),
                TimeFormats.format(record.getCreatedAt()), null);
    }

    private CourseConflictDetails readCourseConflict(String detail) {
        if (detail == null) return null;
        try {
            return json.readValue(detail, CourseConflictDetails.class);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Could not read course conflict history", exception);
        }
    }
}
