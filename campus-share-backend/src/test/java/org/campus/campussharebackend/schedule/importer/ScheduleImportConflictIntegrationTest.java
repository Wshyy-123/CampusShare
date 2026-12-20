package org.campus.campussharebackend.schedule.importer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import java.sql.SQLException;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.campus.campussharebackend.lifecycle.LifecycleMapper;
import org.campus.campussharebackend.resource.mapper.ResourceMapper;
import org.campus.campussharebackend.support.BookingClockTestBase;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

class ScheduleImportConflictIntegrationTest extends BookingClockTestBase {
    private static final String IMPORTS = "/api/v1/admin/schedule-imports";
    private static final String COURSE = "数据结构补课";
    private static final String FILE = "补导课程.csv";

    @Autowired private PlatformTransactionManager transactions;
    @Autowired private ResourceMapper resources;
    @MockitoSpyBean private LifecycleMapper lifecycle;

    @Test
    void cancelsOnlyOverlappingUnusedFutureBookingsAndPreservesTheirHistory() throws Exception {
        long affected = insert(1, 201, "cancelled-by-course", at(10, 0), at(11, 0), "RESERVED", null);
        long adjacent = insert(1, 201, "adjacent", at(11, 30), at(12, 0), "RESERVED", null);
        long elsewhere = insert(2, 401, "same-time-other-resource", at(10, 0), at(11, 0), "RESERVED", null);
        long history = insert(1, 201, "completed-history", at(10, 0), at(10, 45), "COMPLETED", at(7, 50));
        var row = row(5, "201", "10:30", "11:30", COURSE);
        var body = payload("first-import", List.of(row));

        request("preview", body).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items[0].code").value("WILL_CANCEL"))
                .andExpect(jsonPath("$.data.items[0].affectedReservations[0].reservationId").value(Long.toString(affected)));
        assertThat(statusOf(affected)).isEqualTo("RESERVED");
        assertThat(count("SELECT COUNT(*) FROM resource_block")).isZero();
        var result = data(request("confirm", body).andExpect(status().isOk()));
        assertThat(result.path("successCount").asInt()).isEqualTo(1);
        var item = result.at("/items/0");
        assertThat(item.path("rowNumber").asInt()).isEqualTo(5);
        assertThat(item.path("status").asText()).isEqualTo("SUCCESS");
        assertThat(item.at("/affectedReservations/0/status").asText()).isEqualTo("CANCELLED");
        assertThat(statusOf(affected)).isEqualTo("CANCELLED");
        assertThat(statusOf(adjacent)).isEqualTo("RESERVED");
        assertThat(statusOf(elsewhere)).isEqualTo("RESERVED");
        assertThat(statusOf(history)).isEqualTo("COMPLETED");
        assertThat(count("SELECT COUNT(*) FROM reservation")).isEqualTo(4);
        assertThat(count("SELECT COUNT(*) FROM violation_record")).isZero();

        var event = jdbcTemplate.queryForMap("SELECT operator_id, request_id, reason, detail_json FROM reservation_event WHERE reservation_id = ?", affected);
        assertThat(event).containsEntry("operator_id", 4L).containsEntry("request_id", "import-correlation")
                .containsEntry("reason", "COURSE_CONFLICT");
        var details = objectMapper.readTree(event.get("detail_json").toString());
        assertThat(details.path("batchId").asText()).isEqualTo(result.path("batchId").asText());
        assertThat(details.path("scheduleId").asText()).isEqualTo(item.path("scheduleId").asText());
        assertThat(details.path("resourceId").asText()).isEqualTo("201");
        assertThat(details.path("reservationStartAt").asText()).isEqualTo(iso(at(10, 0)));
        assertThat(details.path("courseStartAt").asText()).isEqualTo(iso(at(10, 30)));
        assertThat(details.path("courseEndAt").asText()).isEqualTo(iso(at(11, 30)));
        assertThat(details.path("fileName").asText()).isEqualTo(FILE);

        // 来源快照独立于后来被维护的教学安排。
        jdbcTemplate.update("UPDATE resource_block SET reason = ? WHERE id = ?", "调整后", item.path("scheduleId").asLong());
        mockMvc.perform(get("/api/v1/reservations/" + affected).with(user("student01")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.cancelReason").value("COURSE_CONFLICT"))
                .andExpect(jsonPath("$.data.courseConflict.courseNote").value(COURSE))
                .andExpect(jsonPath("$.data.courseConflict.rowNumber").value(5));
        mockMvc.perform(get("/api/v1/reservations/" + affected).with(user("student02")))
                .andExpect(status().isNotFound());
        create("after-import", at(10, 30), at(11, 0)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("RESOURCE_UNAVAILABLE"));
    }

    @Test
    void importsCoursesAndPreservesStartedOrCheckedInBookingsForManualCoordination() throws Exception {
        long started = insert(1, 201, "at-start", at(8, 0), at(9, 0), "RESERVED", null);
        long later = insert(2, 201, "later-in-same-course", at(9, 0), at(10, 0), "RESERVED", null);
        long arrived = insert(1, 401, "arrived-early", at(9, 0), at(10, 0), "CHECKED_IN", at(7, 55));
        var body = payload("mixed-import", List.of(
                row(2, "201", "08:00", "10:00", COURSE),
                row(4, "401", "09:00", "10:00", COURSE),
                row(7, "201", "11:00", "12:00", COURSE)));
        request("confirm", body).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.successCount").value(3))
                .andExpect(jsonPath("$.data.pendingCount").value(0))
                .andExpect(jsonPath("$.data.errorCount").value(0))
                .andExpect(jsonPath("$.data.items[0].reason").value(org.hamcrest.Matchers.containsString("需要人工协调")))
                .andExpect(jsonPath("$.data.items[0].affectedReservations.length()").value(2))
                .andExpect(jsonPath("$.data.items[1].affectedReservations[0].status").value("CHECKED_IN"))
                .andExpect(jsonPath("$.data.items[2].status").value("SUCCESS"));
        assertThat(statusOf(started)).isEqualTo("RESERVED");
        assertThat(statusOf(later)).isEqualTo("CANCELLED");
        assertThat(statusOf(arrived)).isEqualTo("CHECKED_IN");
        assertThat(count("SELECT COUNT(*) FROM resource_block")).isEqualTo(3);
        assertThat(count("SELECT COUNT(*) FROM reservation_event")).isEqualTo(1);
        assertThat(count("SELECT COUNT(*) FROM violation_record")).isZero();
    }

    @Test
    void rechecksTimeAndSupersedesTeachingBlocksAddedAfterPreview() throws Exception {
        long due = insert(1, 201, "preview-time", at(9, 0), at(10, 0), "RESERVED", null);
        long blocked = insert(2, 401, "new-block", at(10, 0), at(11, 0), "RESERVED", null);
        var body = payload("stale-preview", List.of(row(2, "201", "09:00", "10:00", COURSE),
                row(3, "401", "10:00", "11:00", COURSE)));
        request("preview", body).andExpect(status().isOk()).andExpect(jsonPath("$.data.summary.ready").value(2));
        when(bookingClock.instant()).thenReturn(at(9, 0).atZone(ZONE).toInstant());
        seedTeachingBlock(401, at(10, 30), at(11, 30));
        request("confirm", body).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.successCount").value(2))
                .andExpect(jsonPath("$.data.replacedCount").value(1))
                .andExpect(jsonPath("$.data.items[0].affectedReservations[0].status").value("RESERVED"))
                .andExpect(jsonPath("$.data.items[1].affectedReservations[0].status").value("CANCELLED"));
        assertThat(statusOf(due)).isEqualTo("RESERVED");
        assertThat(statusOf(blocked)).isEqualTo("CANCELLED");
        assertThat(count("SELECT COUNT(*) FROM resource_block")).isEqualTo(2);
    }

    @Test
    void sameRequestReplaysExactResultAndSeparateUploadReusesTheCourse() throws Exception {
        long id = insert(1, 201, "only-one-event", at(10, 0), at(11, 0), "RESERVED", null);
        var rows = List.of(row(2, "201", "10:00", "11:00", COURSE), row(5, "201", "10:00", "11:00", "  " + COURSE));
        var body = payload("same-submission", rows);
        var first = data(request("confirm", body).andExpect(status().isOk()));
        assertThat(first.path("successCount").asInt()).isEqualTo(1);
        assertThat(first.path("duplicateCount").asInt()).isEqualTo(1);
        assertThat(data(request("confirm", body).andExpect(status().isOk()))).isEqualTo(first);
        request("confirm", payload("same-submission", List.of(row(2, "201", "10:00", "11:00", "另一门课"))))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("IDEMPOTENCY_CONFLICT"));

        var reupload = data(request("confirm", Map.of("importType", "DATE", "fileName", "改名后的课表.csv",
                        "rows", List.of(rows.getFirst()), "clientRequestId", "another-submission"))
                .andExpect(status().isOk()));
        assertThat(reupload.path("successCount").asInt()).isZero();
        assertThat(reupload.at("/items/0/code").asText()).isEqualTo("ALREADY_IMPORTED");
        assertThat(reupload.at("/items/0/sourceBatchId").asText()).isEqualTo(first.path("batchId").asText());
        assertThat(reupload.at("/items/0/scheduleId").asText()).isEqualTo(first.at("/items/0/scheduleId").asText());
        assertThat(count("SELECT COUNT(*) FROM schedule_import_batch")).isEqualTo(2);
        assertThat(count("SELECT COUNT(*) FROM resource_block")).isEqualTo(1);
        assertThat(count("SELECT COUNT(*) FROM resource_schedule_event")).isEqualTo(1);
        assertThat(count("SELECT COUNT(*) FROM reservation_event WHERE reservation_id = ?", id)).isEqualTo(1);

        var recovered = data(mockMvc.perform(get(IMPORTS + "/" + first.path("batchId").asText())
                .with(user("admin01").roles("RESOURCE_ADMIN"))).andExpect(status().isOk()));
        assertThat(recovered.path("id").isTextual()).isTrue();
        assertThat(recovered.path("fileName").asText()).isEqualTo(FILE);
        assertThat(recovered.path("result")).isEqualTo(first);
        mockMvc.perform(get(IMPORTS + "/" + first.path("batchId").asText()).with(user("student01")))
                .andExpect(status().isForbidden());
    }

    @Test
    void invalidReplacementPreservesExistingWeeklyOccurrences() throws Exception {
        var day = at(0, 0).toLocalDate();
        var monday = day.with(java.time.temporal.TemporalAdjusters.previousOrSame(java.time.DayOfWeek.MONDAY));
        var config = Map.of("firstWeekStartDate", monday.toString(), "periods",
                List.of(Map.of("period", 1, "startTime", "10:00", "endTime", "11:00")));
        var weeklyRow = Map.of("rowNumber", 4, "resourceId", "201", "weeks", "2,1-2", "weekday", day.getDayOfWeek().getValue(),
                "periodStart", 1, "periodEnd", 1, "note", COURSE);
        long id = insert(1, 201, "weekly-conflict", at(10, 0), at(11, 0), "RESERVED", null);
        var result = data(request("confirm", Map.of("importType", "WEEKLY", "fileName", "周期.csv",
                "clientRequestId", "weekly", "config", config, "rows", List.of(weeklyRow)))
                .andExpect(status().isOk()));
        assertThat(result.path("successCount").asInt()).isEqualTo(2);
        assertThat(result.at("/items/0/rowNumber").asInt()).isEqualTo(4);
        assertThat(result.at("/items/0/expandedFrom").asText()).startsWith("第1周");
        assertThat(result.at("/items/1/expandedFrom").asText()).startsWith("第2周");
        assertThat(statusOf(id)).isEqualTo("CANCELLED");
        request("confirm", payload("malformed-then-valid", List.of(
                row(2, "201", "24:15", "12:00", "异常时间"), row(7, "201", "13:00", "14:00", "正常课程"))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.items[0].status").value("ERROR"))
                .andExpect(jsonPath("$.data.items[1].code").value("BATCH_INVALID"))
                .andExpect(jsonPath("$.data.replacedCount").value(0));
        assertThat(count("SELECT COUNT(*) FROM resource_block WHERE source_batch_id = ?",
                result.path("batchId").asLong())).isEqualTo(2);
    }

    @Test
    void latestFileReplacesChangedAndOmittedCoursesAndKeepsNonTeachingBlocks() throws Exception {
        var previous = payload("previous-timetable", List.of(
                row(2, "201", "09:00", "10:00", "调时间的课程"),
                row(3, "401", "10:00", "11:00", "已取消的课程"),
                row(4, "201", "12:00", "13:00", "保留的课程")));
        var old = data(request("confirm", previous).andExpect(status().isOk()));
        jdbcTemplate.update("""
                INSERT INTO resource_block(resource_id,block_type,start_at,end_at,reason)
                VALUES(201,'DISABLED',?,?,'检修'),(401,'TEACHING',?,?,'手工安排')
                """, at(11, 0), at(11, 15), at(14, 0), at(15, 0));
        var latest = payload("latest-timetable", List.of(
                row(2, "201", "11:00", "12:00", "调时间的课程"),
                row(3, "201", "12:00", "13:00", "保留的课程")));
        request("preview", latest).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.replacedCount").value(2));
        assertThat(count("SELECT COUNT(*) FROM resource_block WHERE source_batch_id IS NOT NULL")).isEqualTo(3);
        request("confirm", latest).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.replacedCount").value(2))
                .andExpect(jsonPath("$.data.successCount").value(1))
                .andExpect(jsonPath("$.data.duplicateCount").value(1));
        assertThat(count("SELECT COUNT(*) FROM resource_block WHERE source_batch_id IS NOT NULL")).isEqualTo(2);
        assertThat(count("SELECT COUNT(*) FROM resource_block WHERE source_batch_id IS NULL")).isEqualTo(2);
        assertThat(count("SELECT COUNT(*) FROM resource_schedule_event WHERE operation = 'DELETE'")).isEqualTo(2);
        assertThat(data(request("confirm", previous).andExpect(status().isOk()))).isEqualTo(old);
        assertThat(count("SELECT COUNT(*) FROM resource_block WHERE source_batch_id IS NOT NULL")).isEqualTo(2);
    }

    @Test
    void overlapInsideLatestFileDoesNotReplaceEarlierValidTimetable() throws Exception {
        request("confirm", payload("previous", List.of(row(2, "401", "14:00", "15:00", COURSE))))
                .andExpect(status().isOk());
        request("confirm", payload("bad-latest", List.of(row(2, "201", "09:00", "11:00", "甲课"),
                row(3, "201", "10:00", "12:00", "乙课"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items[1].code").value("FILE_OVERLAP"))
                .andExpect(jsonPath("$.data.successCount").value(0));
        assertThat(count("SELECT COUNT(*) FROM resource_block WHERE resource_id = 401")).isEqualTo(1);
        assertThat(count("SELECT COUNT(*) FROM resource_block WHERE resource_id = 201")).isZero();
    }

    @Test
    void rollsBackEarlierRowsAndFailedCancellationWhenHistoryWriteFails() throws Exception {
        request("confirm", payload("before-audit-error", List.of(row(2, "401", "14:00", "15:00", COURSE))))
                .andExpect(status().isOk());
        long id = insert(1, 201, "rollback-booking", at(10, 0), at(11, 0), "RESERVED", null);
        doThrow(new IllegalStateException("test history failure")).when(lifecycle)
                .insertCourseConflictEvent(eq(id), anyLong(), any(), anyString(), anyString());
        var body = payload("history-failure", List.of(row(2, "201", "09:00", "10:00", COURSE),
                row(3, "201", "10:00", "11:00", COURSE)));
        request("confirm", body).andExpect(status().isInternalServerError());
        assertThat(statusOf(id)).isEqualTo("RESERVED");
        assertThat(count("SELECT COUNT(*) FROM resource_block WHERE resource_id = 401")).isEqualTo(1);
        assertThat(count("SELECT COUNT(*) FROM resource_block WHERE resource_id = 201")).isZero();
        assertThat(count("SELECT COUNT(*) FROM reservation_event")).isZero();
        assertThat(count("SELECT COUNT(*) FROM resource_schedule_event")).isEqualTo(1);
        assertThat(count("SELECT COUNT(*) FROM schedule_import_batch")).isEqualTo(1);
        assertThat(count("SELECT COUNT(*) FROM violation_record")).isZero();
    }

    @Test
    void simultaneousConfirmRetriesShareOneCommittedBatch() throws Exception {
        long id = insert(1, 201, "parallel-retry-booking", at(10, 0), at(11, 0), "RESERVED", null);
        var body = payload("parallel-retry", List.of(row(2, "201", "10:00", "11:00", COURSE)));
        var start = new CountDownLatch(1);
        Callable<JsonNode> confirm = () -> {
            if (!start.await(5, TimeUnit.SECONDS)) throw new IllegalStateException("start timeout");
            return data(request("confirm", body).andExpect(status().isOk()));
        };
        try (var workers = Executors.newFixedThreadPool(2)) {
            var first = workers.submit(confirm);
            var second = workers.submit(confirm);
            start.countDown();
            assertThat(first.get(15, TimeUnit.SECONDS)).isEqualTo(second.get(15, TimeUnit.SECONDS));
        }
        assertThat(count("SELECT COUNT(*) FROM schedule_import_batch")).isEqualTo(1);
        assertThat(count("SELECT COUNT(*) FROM resource_block")).isEqualTo(1);
        assertThat(count("SELECT COUNT(*) FROM reservation_event WHERE reservation_id = ?", id)).isEqualTo(1);
    }

    @Test
    void importerReadsBookingCommittedWhileItWaitedForMysqlResourceLock() throws Exception {
        requireMysql57();
        var body = payload("booking-first", List.of(row(2, "201", "10:00", "11:00", COURSE)));
        var outcome = runInLockOrder(
                () -> responseStatus(create("booking-before-course", at(10, 0), at(11, 0))),
                () -> responseStatus(request("confirm", body)));
        assertThat(outcome).containsExactly(201, 200);
        assertThat(count("SELECT COUNT(*) FROM reservation WHERE status = 'CANCELLED' AND cancel_reason = 'COURSE_CONFLICT'")).isEqualTo(1);
        assertThat(count("SELECT COUNT(*) FROM reservation_event WHERE reason = 'COURSE_CONFLICT'")).isEqualTo(1);
        assertNoOverlap();
    }

    @Test
    void bookingReadsTeachingBlockCommittedWhileItWaitedForMysqlResourceLock() throws Exception {
        requireMysql57();
        var body = payload("import-first", List.of(row(2, "201", "10:00", "11:00", COURSE)));
        var outcome = runInLockOrder(() -> responseStatus(request("confirm", body)),
                () -> responseStatus(create("booking-after-course", at(10, 0), at(11, 0))));
        assertThat(outcome).containsExactly(200, 409);
        assertThat(count("SELECT COUNT(*) FROM reservation")).isZero();
        assertNoOverlap();
    }

    private List<Integer> runInLockOrder(Callable<Integer> holder, Callable<Integer> waiter) throws Exception {
        var locked = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        try (var workers = Executors.newFixedThreadPool(2)) {
            var first = workers.submit(() -> new TransactionTemplate(transactions).execute(tx -> {
                resources.lockById(201);
                locked.countDown();
                try {
                    if (!release.await(12, TimeUnit.SECONDS)) throw new IllegalStateException("release timeout");
                    return holder.call();
                } catch (Exception exception) {
                    throw new IllegalStateException(exception);
                }
            }));
            try {
                assertThat(locked.await(5, TimeUnit.SECONDS)).isTrue();
                var second = workers.submit(waiter);
                await().atMost(Duration.ofSeconds(8)).until(() -> count(
                        "SELECT COUNT(*) FROM information_schema.INNODB_LOCK_WAITS") > 0);
                release.countDown();
                return List.of(first.get(10, TimeUnit.SECONDS), second.get(10, TimeUnit.SECONDS));
            } finally {
                release.countDown();
            }
        }
    }

    private void requireMysql57() throws SQLException {
        try (var connection = jdbcTemplate.getDataSource().getConnection()) {
            assumeTrue(connection.getMetaData().getDatabaseProductName().equals("MySQL")
                    && connection.getMetaData().getDatabaseProductVersion().startsWith("5.7."),
                    "Inspect MySQL 5.7 lock waits in the isolation test");
        }
    }

    private void assertNoOverlap() {
        assertThat(count("SELECT COUNT(*) FROM resource_block WHERE block_type = 'TEACHING'")).isEqualTo(1);
        assertThat(count("""
                SELECT COUNT(*) FROM reservation r JOIN resource_block b ON r.resource_id = b.resource_id
                    AND r.start_at < b.end_at AND r.end_at > b.start_at
                WHERE r.status IN ('RESERVED','CHECKED_IN') AND b.block_type = 'TEACHING'
                """)).isZero();
        assertThat(count("SELECT COUNT(*) FROM violation_record")).isZero();
    }

    private LocalDateTime at(int h, int m) { return tomorrowAt(h, m); }

    private long insert(long userId, long resourceId, String key, LocalDateTime start, LocalDateTime end,
                        String state, LocalDateTime checkIn) {
        return insertReservation(userId, resourceId, key, start, end, state, null, checkIn);
    }

    private String statusOf(long id) {
        return jdbcTemplate.queryForObject("SELECT status FROM reservation WHERE id = ?", String.class, id);
    }

    private int count(String query, Object... args) {
        return jdbcTemplate.queryForObject(query, Integer.class, args);
    }

    private Map<String, Object> row(int n, String resourceId, String start, String end, String note) {
        return Map.of("rowNumber", n, "resourceId", resourceId, "date", at(0, 0).toLocalDate().toString(),
                "startTime", start, "endTime", end, "note", note);
    }

    private Map<String, Object> payload(String key, List<Map<String, Object>> rows) {
        return Map.of("importType", "DATE", "fileName", FILE, "clientRequestId", key, "rows", rows);
    }

    private ResultActions request(String suffix, Object payload) throws Exception {
        return mockMvc.perform(post(IMPORTS + "/" + suffix).with(user("admin01").roles("RESOURCE_ADMIN"))
                .with(csrf()).header("X-Request-Id", "import-correlation").contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(payload)));
    }

    private ResultActions create(String key, LocalDateTime start, LocalDateTime end) throws Exception {
        return mockMvc.perform(post("/api/v1/reservations").with(user("student02")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(objectMapper.writeValueAsString(Map.of(
                        "resourceId", "201", "startTime", iso(start), "endTime", iso(end), "clientRequestId", key))));
    }

    private int responseStatus(ResultActions action) { return action.andReturn().getResponse().getStatus(); }

    private JsonNode data(ResultActions action) throws Exception {
        return objectMapper.readTree(action.andReturn().getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8)).path("data");
    }
}
