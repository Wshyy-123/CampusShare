package org.campus.campussharebackend.reservation;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Connection;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.campus.campussharebackend.common.BusinessException;
import org.campus.campussharebackend.reservation.dto.CreateReservationRequest;
import org.campus.campussharebackend.reservation.service.ReservationService;
import org.campus.campussharebackend.service.SportsReservationService;
import org.campus.campussharebackend.support.BookingClockTestBase;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;

/**
 * XIA-44 验收二：预约与取消并行时，已生效的资源限制仍被执行。
 *
 * <p>取消走 SportsReservationService（体育/教室/讨论室可主动取消），创建走 ReservationService。
 * 两者按共同锁顺序（resource 行 → reservation 行）串行化，因此并发只允许两种结果：
 * 取消先提交时新预约成功、旧记录 CANCELLED；创建先拿到冲突锁时新预约 409、旧记录仍被取消。
 * 两种情况都不能留下两条生效预约，取消事件也只能写一次。</p>
 */
class ReservationCancelConcurrencyTest extends BookingClockTestBase {

    @Autowired
    private ReservationService reservationService;

    @Autowired
    private SportsReservationService sportsReservationService;

    @Test
    void concurrentCancelAndCreateLeavesAtMostOneActiveReservation() throws Exception {
        Assumptions.assumeTrue(isMysql(), "MySQL 行锁并发用例；H2 只覆盖服务逻辑");
        LocalDateTime start = tomorrowAt(10, 0);
        LocalDateTime end = start.plusHours(1);
        long existing = insertReservation(1, 201, "cancel-race-seed", start, end, "RESERVED", null, null);

        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch go = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        String cancelResult;
        String createResult;
        try {
            Future<String> cancel = pool.submit(() -> {
                ready.countDown();
                if (!go.await(5, TimeUnit.SECONDS)) {
                    return "GO_TIMEOUT";
                }
                try {
                    sportsReservationService.cancel(1L, existing);
                    return "CANCELLED";
                } catch (BusinessException exception) {
                    return "ERROR:" + exception.code();
                }
            });
            Future<String> create = pool.submit(() -> attemptCreate(
                    "student02", 201, start, end, "cancel-race-new", ready, go));
            assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
            go.countDown();
            cancelResult = cancel.get(15, TimeUnit.SECONDS);
            createResult = create.get(15, TimeUnit.SECONDS);
        } finally {
            pool.shutdownNow();
        }

        assertThat(cancelResult).isEqualTo("CANCELLED");
        assertThat(createResult).isIn("CREATED", "RESERVATION_CONFLICT");
        // 取消已释放时段：新预约成功则恰好一条生效，否则一条都不剩；任何情况下都不能超出一条。
        assertThat(activeCount(201, start, end))
                .as("取消与新建并行后同一时段最多一条生效预约")
                .isEqualTo("CREATED".equals(createResult) ? 1 : 0);
        assertThat(statusOf(existing)).isEqualTo("CANCELLED");
        assertThat(eventCount(existing, "CANCELLED")).isEqualTo(1);
        if ("CREATED".equals(createResult)) {
            assertThat(activeUserOf(201, start, end))
                    .as("取消释放后的时段只能由新预约占用")
                    .isEqualTo(2L);
        }
    }

    @Test
    void createAfterCancelReusesFreedSlot() throws Exception {
        LocalDateTime start = tomorrowAt(12, 0);
        LocalDateTime end = start.plusHours(1);
        long existing = insertReservation(1, 201, "cancel-then-create-seed", start, end, "RESERVED", null, null);

        sportsReservationService.cancel(1L, existing);
        CountDownLatch noWait = new CountDownLatch(0);
        String result = attemptCreate("student02", 201, start, end, "cancel-then-create-new", noWait, noWait);

        assertThat(result).isEqualTo("CREATED");
        assertThat(statusOf(existing)).isEqualTo("CANCELLED");
        assertThat(activeCount(201, start, end)).isEqualTo(1);
        assertThat(activeUserOf(201, start, end)).isEqualTo(2L);
    }

    private String attemptCreate(String account, long resourceId, LocalDateTime start, LocalDateTime end,
                                 String clientRequestId, CountDownLatch ready, CountDownLatch go) {
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(new UsernamePasswordAuthenticationToken(
                account, null, List.of(new SimpleGrantedAuthority("ROLE_STUDENT"))));
        SecurityContextHolder.setContext(context);
        try {
            ready.countDown();
            if (!go.await(5, TimeUnit.SECONDS)) {
                return "GO_TIMEOUT";
            }
            ReservationService.CreateResult result = reservationService.create(new CreateReservationRequest(
                    Long.toString(resourceId), offset(start), offset(end), clientRequestId));
            return result.created() ? "CREATED" : "REPLAY";
        } catch (BusinessException exception) {
            return exception.code();
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            return "INTERRUPTED";
        } finally {
            SecurityContextHolder.clearContext();
        }
    }

    private int activeCount(long resourceId, LocalDateTime start, LocalDateTime end) {
        Integer value = jdbcTemplate.queryForObject("""
                SELECT COUNT(*) FROM reservation
                WHERE resource_id = ? AND status IN ('RESERVED', 'CHECKED_IN')
                  AND start_at < ? AND end_at > ?
                """, Integer.class, resourceId, end, start);
        return value == null ? 0 : value;
    }

    private Long activeUserOf(long resourceId, LocalDateTime start, LocalDateTime end) {
        return jdbcTemplate.queryForObject("""
                SELECT user_id FROM reservation
                WHERE resource_id = ? AND status IN ('RESERVED', 'CHECKED_IN')
                  AND start_at < ? AND end_at > ?
                """, Long.class, resourceId, end, start);
    }

    private String statusOf(long reservationId) {
        return jdbcTemplate.queryForObject(
                "SELECT status FROM reservation WHERE id = ?", String.class, reservationId);
    }

    private int eventCount(long reservationId, String eventType) {
        Integer value = jdbcTemplate.queryForObject("""
                SELECT COUNT(*) FROM reservation_event WHERE reservation_id = ? AND event_type = ?
                """, Integer.class, reservationId, eventType);
        return value == null ? 0 : value;
    }

    private boolean isMysql() {
        if (jdbcTemplate.getDataSource() == null) {
            return false;
        }
        try (Connection connection = jdbcTemplate.getDataSource().getConnection()) {
            return connection.getMetaData().getDatabaseProductName().toLowerCase().contains("mysql");
        } catch (SQLException exception) {
            return false;
        }
    }
}
