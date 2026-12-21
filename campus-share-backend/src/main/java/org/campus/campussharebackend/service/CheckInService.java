package org.campus.campussharebackend.service;

import java.time.Clock;
import org.campus.campussharebackend.reservation.service.LibraryGate;
import java.util.Objects;
import org.campus.campussharebackend.common.BusinessException;
import org.campus.campussharebackend.common.RequestIdContext;
import org.campus.campussharebackend.common.TimeFormats;
import org.campus.campussharebackend.entity.Reservation;
import org.campus.campussharebackend.lifecycle.LifecycleMapper;
import org.campus.campussharebackend.lifecycle.SeatArrivalDeadline;
import org.campus.campussharebackend.mapper.ReservationMapper;
import org.campus.campussharebackend.reservation.mapper.ReservationRepository;
import org.campus.campussharebackend.resource.entity.ResourceRecord;
import org.campus.campussharebackend.resource.mapper.ResourceMapper;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** XIA-10 simulated library card events, using the shared account, database and lock order. */
@Service
public class CheckInService {
    private final ReservationMapper reservations;
    private final ResourceMapper resources;
    private final ReservationRepository history;
    private final LifecycleMapper lifecycle;
    private final Clock clock;

    public CheckInService(ReservationMapper reservations, ResourceMapper resources,
                          ReservationRepository history, LifecycleMapper lifecycle,
                          @Qualifier("lifecycleClock") Clock clock) {
        this.reservations = reservations;
        this.resources = resources;
        this.history = history;
        this.lifecycle = lifecycle;
        this.clock = clock;
    }

    @Transactional
    public void enter(long userId, long reservationId, long seatId) {
        var locked = lock(userId, reservationId, seatId);
        var reservation = locked.reservation();
        // A repeated entry confirms the same event, including after its original arrival deadline.
        if ("CHECKED_IN".equals(reservation.getStatus()) && reservation.getCheckInAt() != null) return;
        if (!"RESERVED".equals(reservation.getStatus())) {
            throw conflict("当前预约不能刷卡入场，已失效预约不会恢复");
        }
        var now = TimeFormats.now(clock);
        if (reservation.getAcceptedAt() == null || now.isBefore(reservation.getAcceptedAt())
                || !now.toLocalDate().equals(reservation.getStartAt().toLocalDate())
                || SeatArrivalDeadline.expired(reservation.getAcceptedAt(), reservation.getStartAt(), reservation.getEndAt(), now)
                || reservation.getEndAt() == null || !now.isBefore(reservation.getEndAt())) {
            throw conflict("已超过到馆期限或预约已经结束，不能刷卡入场");
        }
        if (!locked.resource().isEnabled()
                || lifecycle.lockOverlappingBlock(seatId, reservation.getStartAt(), reservation.getEndAt()) != null) {
            throw new BusinessException(409, "RESOURCE_UNAVAILABLE", "座位已停用或预约时段不可使用");
        }
        if (reservations.checkInIfReserved(reservationId, now) != 1) {
            throw conflict("预约状态已变化，请刷新后重试");
        }
        LibraryGate.set(userId,now,true);
        history.insertEvent(reservationId, "CHECKED_IN", userId, now,
                RequestIdContext.get(), "CARD_SIMULATION_ENTRY:" + seatId);
    }

    @Transactional
    public void leave(long userId, long reservationId, long seatId) {
        var reservation = lock(userId, reservationId, seatId).reservation();
        if ("COMPLETED".equals(reservation.getStatus()) && reservation.getCheckInAt() != null
                && reservation.getCheckOutAt() != null) return;
        if (!"CHECKED_IN".equals(reservation.getStatus()) || reservation.getCheckInAt() == null) {
            throw conflict("尚未刷卡入场或预约已失效，不能刷卡离场");
        }
        var now = TimeFormats.now(clock);
        var last = lifecycle.lastAway(reservationId);
        if (!now.isBefore(reservation.getEndAt()) || (last != null && !"TEMP_RETURN".equals(last.kind())))
            throw conflict("已闭馆或正在暂离，请核对状态");
        if (now.isBefore(reservation.getCheckInAt())) throw conflict("离场时间不能早于入场时间");
        // Library departure ends this booking immediately, including before its reserved end.
        if (reservations.checkOutIfCheckedIn(reservationId, now) != 1) {
            throw conflict("预约状态已变化，请刷新后重试");
        }
        LibraryGate.set(userId,now,false);
        history.insertEvent(reservationId, "COMPLETED", userId, now,
                RequestIdContext.get(), "CARD_SIMULATION_EXIT:" + seatId);
    }

    public boolean inside(long user) {
        return LibraryGate.inside(user,TimeFormats.now(clock));
    }

    @Transactional
    public boolean gate(long user, boolean enter) {
        history.lockOwner(user);
        var now=TimeFormats.now(clock);
        var day=now.toLocalDate().atStartOfDay();
        if (history.personal(user,"today",day,day.plusDays(1),null).stream()
                .anyMatch(r -> "LIBRARY_SEAT".equals(r.getResourceType())))
            throw conflict("已有今日座位，请从预约详情办理刷卡或暂离");
        LibraryGate.set(user,now,enter);
        return enter;
    }

    public record BreakState(String state, String deadline) {}

    @Transactional
    public BreakState pause(long user, long id, long seat, String action) {
        var r = lock(user, id, seat).reservation();
        if (!"CHECKED_IN".equals(r.getStatus())) throw conflict("仅使用中的座位可办理暂离");
        var now = TimeFormats.now(clock);
        var last = lifecycle.lastAway(id);
        boolean away = last != null && !"TEMP_RETURN".equals(last.kind());
        var deadline = away ? lifecycle.awaySince(id).plusMinutes(60) : now.plusMinutes(60);
        if (r.getEndAt().isBefore(deadline)) deadline = r.getEndAt();
        if (!now.isBefore(deadline)) throw conflict("已超过保留期限，请刷新");
        String state = away ? last.kind() : "INSIDE";
        if ("status".equals(action)) return new BreakState(state, away ? TimeFormats.format(deadline) : null);
        if ("start".equals(action) && !away) state = "TEMP_LEAVE";
        else if ("exit".equals(action) && "TEMP_LEAVE".equals(state)) state = "TEMP_EXIT";
        else if ("return".equals(action) && "TEMP_EXIT".equals(state)) state = "TEMP_RETURN";
        else if ("return".equals(action) && "TEMP_LEAVE".equals(state)) {
            finish(r.getId(), user, now, "TEMP_NO_EXIT");
            return new BreakState("RELEASED", null);
        } else throw conflict("暂离状态已变化，请刷新");
        LibraryGate.set(user,now,"TEMP_RETURN".equals(state));
        history.insertEvent(id,state,user,now,RequestIdContext.get(),state);
        return "TEMP_RETURN".equals(state) ? new BreakState("INSIDE",null) : new BreakState(state,TimeFormats.format(deadline));
    }

    @Transactional
    public void expireSeat(LifecycleMapper.Candidate c) {
        var resource = lifecycle.lockResource(c.resourceId());
        if (resource == null || !"LIBRARY_SEAT".equals(resource.resourceType())) return;
        var r = lifecycle.lockReservation(c.id());
        if (r == null || r.resourceId()!=c.resourceId() || !"CHECKED_IN".equals(r.status())) return;
        var now = TimeFormats.now(clock);
        var last = lifecycle.lastAway(r.id());
        boolean away = last != null && !"TEMP_RETURN".equals(last.kind());
        if (!now.isBefore(r.endAt()) || (away && !now.isBefore(lifecycle.awaySince(r.id()).plusMinutes(60))))
            finish(r.id(),r.userId(),now,away ? "TEMP_TIMEOUT" : "NO_EXIT");
    }

    private void finish(long id,long user,java.time.LocalDateTime now,String reason) {
        LibraryGate.set(user,now,false);
        if (lifecycle.finishSeat(id,now)!=1) throw conflict("座位已释放");
        lifecycle.seatPenalty(id,user,reason,now);
        history.insertEvent(id,"COMPLETED",null,now,java.util.UUID.randomUUID().toString(),reason);
    }

    private LockedSeat lock(long userId, long reservationId, long seatId) {
        var snapshot = reservations.findById(reservationId);
        if (snapshot == null || !Objects.equals(snapshot.getUserId(), userId)) throw notFound();
        var resource = resources.lockById(snapshot.getResourceId());
        var reservation = reservations.findByIdForUpdate(reservationId);
        if (resource == null || reservation == null || !Objects.equals(reservation.getUserId(), userId)
                || !Objects.equals(reservation.getResourceId(), resource.getId())) throw notFound();
        if (!"LIBRARY_SEAT".equals(resource.getResourceType())) throw conflict("刷卡仅适用于图书馆座位预约");
        if (resource.getId() != seatId) {
            throw new BusinessException(409, "WRONG_PLACE", "刷卡座位与预约座位不一致");
        }
        return new LockedSeat(reservation, resource);
    }

    private static BusinessException conflict(String message) {
        return new BusinessException(409, "INVALID_STATE", message);
    }

    private static BusinessException notFound() {
        return new BusinessException(404, "RESERVATION_NOT_FOUND", "预约不存在或无权操作");
    }

    private record LockedSeat(Reservation reservation, ResourceRecord resource) {}
}
