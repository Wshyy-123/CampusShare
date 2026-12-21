package org.campus.campussharebackend.controller;

import jakarta.validation.Valid;
import org.campus.campussharebackend.auth.CurrentUserProvider;
import org.campus.campussharebackend.common.ApiResponse;
import org.campus.campussharebackend.common.BusinessException;
import org.campus.campussharebackend.reservation.dto.CardSwipeRequest;
import org.campus.campussharebackend.reservation.service.ReservationService;
import org.campus.campussharebackend.reservation.vo.ReservationVO;
import org.campus.campussharebackend.service.CheckInService;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/library/reservations")
public class CheckInController {
    private final CheckInService checkIn;
    private final ReservationService reservations;
    private final CurrentUserProvider users;

    public CheckInController(CheckInService checkIn, ReservationService reservations, CurrentUserProvider users) {
        this.checkIn = checkIn;
        this.reservations = reservations;
        this.users = users;
    }

    @PostMapping("/{reservationId}/check-in")
    public ApiResponse<ReservationVO> enter(@PathVariable String reservationId, @Valid @RequestBody CardSwipeRequest swipe) {
        long id = parseId(reservationId);
        checkIn.enter(users.require().userId(), id, parseId(swipe.resourceId()));
        return ApiResponse.ok("刷卡入场成功", reservations.detail(id));
    }

    @PostMapping("/{reservationId}/check-out")
    public ApiResponse<ReservationVO> leave(@PathVariable String reservationId, @Valid @RequestBody CardSwipeRequest swipe) {
        long id = parseId(reservationId);
        checkIn.leave(users.require().userId(), id, parseId(swipe.resourceId()));
        return ApiResponse.ok("刷卡离场成功，座位已释放", reservations.detail(id));
    }

    @PostMapping("/{reservationId}/break/{action}")
    public ApiResponse<CheckInService.BreakState> pause(@PathVariable String reservationId,
            @PathVariable String action, @Valid @RequestBody CardSwipeRequest swipe) {
        return ApiResponse.ok("OK",checkIn.pause(users.require().userId(),parseId(reservationId),parseId(swipe.resourceId()),action));
    }

    @PostMapping("/gate/{action}")
    public ApiResponse<Boolean> gate(@PathVariable String action) {
        var user=users.require();
        if ("RESOURCE_ADMIN".equals(user.role()) || !java.util.Set.of("enter","leave").contains(action))
            throw new BusinessException(403,"FORBIDDEN","不允许此操作");
        return ApiResponse.ok("OK",checkIn.gate(user.userId(),"enter".equals(action)));
    }

    @GetMapping("/gate")
    public ApiResponse<Boolean> inside() {
        return ApiResponse.ok("OK",checkIn.inside(users.require().userId()));
    }

    private static long parseId(String raw) {
        try {
            long id = Long.parseLong(raw);
            if (id > 0) return id;
        } catch (NumberFormatException ignored) { }
        throw new BusinessException(400, "INVALID_ARGUMENT", "预约或座位编号不合法");
    }
}
