package org.campus.campussharebackend.reservation.controller;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import org.campus.campussharebackend.common.ApiResponse;
import org.campus.campussharebackend.common.PageResponse;
import org.campus.campussharebackend.reservation.service.ReservationService;
import org.campus.campussharebackend.reservation.vo.AdminReservationVO;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * XIA-48 管理员预约查询。访问权限由 SecurityConfig 的 /api/v1/admin/** 规则校验，
 * 服务层再次确认角色，避免绕过网关。
 */
@RestController
@RequestMapping("/api/v1/admin/reservations")
public class AdminReservationController {

    private final ReservationService reservationService;

    public AdminReservationController(ReservationService reservationService) {
        this.reservationService = reservationService;
    }

    public record ClassroomReview(@NotNull Boolean approved, @Size(max = 500) String reason) {}

    @PostMapping("/{id}/review")
    public ApiResponse<AdminReservationVO> review(@PathVariable long id,
                                                   @Valid @RequestBody ClassroomReview request) {
        return ApiResponse.ok("OK", reservationService.reviewClassroom(id, request.approved(), request.reason()));
    }

    @GetMapping
    public ApiResponse<PageResponse<AdminReservationVO>> list(
            @RequestParam(required = false) String location,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String category,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int size) {
        return ApiResponse.ok("OK",
                reservationService.adminList(location, date, status, category, page, size));
    }
}
