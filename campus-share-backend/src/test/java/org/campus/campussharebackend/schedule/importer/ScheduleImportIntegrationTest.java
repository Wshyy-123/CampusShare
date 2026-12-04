package org.campus.campussharebackend.schedule.importer;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.campus.campussharebackend.support.IntegrationTestBase;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithAnonymousUser;
import org.springframework.security.test.context.support.WithMockUser;

@WithMockUser(username = "admin01", roles = "RESOURCE_ADMIN")
class ScheduleImportIntegrationTest extends IntegrationTestBase {

    @org.junit.jupiter.api.BeforeEach
    void resetImportBatches() {
        jdbcTemplate.update("DELETE FROM schedule_import_batch");
    }

    private String body(Object payload) throws Exception {
        return objectMapper.writeValueAsString(payload);
    }

    private Map<String, Object> dateRow(int row, String resourceId, String date, String start, String end, String note) {
        return Map.of("rowNumber", row, "resourceId", resourceId, "date", date,
                "startTime", start, "endTime", end, "note", note == null ? "" : note);
    }

    @Test
    void datePreviewClassifiesReadyErrorAndPending() throws Exception {
        String tomorrow = LocalDate.now(ZONE).plusDays(1).toString();
        // 先为 201 建立一条有效预约，用于冲突待处理校验
        insertReservation(1, 201, "import-conflict", tomorrowAt(10, 0), tomorrowAt(11, 0),
                "RESERVED", null, null);

        var rows = List.of(
                dateRow(2, "101", tomorrow, "09:00", "10:00", "软件工程"),
                dateRow(3, "999999", tomorrow, "09:00", "10:00", "不存在"),
                dateRow(4, "101", tomorrow, "10:00", "09:00", "时间倒置"),
                dateRow(5, "201", tomorrow, "10:30", "11:30", "冲突预约"));
        var payload = Map.of("importType", "DATE", "fileName", "date.csv", "rows", rows);

        mockMvc.perform(post("/api/v1/admin/schedule-imports/preview")
                        .with(csrf()).contentType(MediaType.APPLICATION_JSON).content(body(payload)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.summary.total").value(4))
                .andExpect(jsonPath("$.data.summary.ready").value(1))
                .andExpect(jsonPath("$.data.summary.error").value(2))
                .andExpect(jsonPath("$.data.summary.pending").value(1))
                .andExpect(jsonPath("$.data.items[?(@.rowNumber == 2 && @.status == 'READY')]").exists())
                .andExpect(jsonPath("$.data.items[?(@.rowNumber == 3 && @.status == 'ERROR')]").exists())
                .andExpect(jsonPath("$.data.items[?(@.rowNumber == 5 && @.status == 'PENDING')]").exists());
    }

    @Test
    void dateConfirmWritesTeachingBlocksAndTracesBatch() throws Exception {
        String tomorrow = LocalDate.now(ZONE).plusDays(1).toString();
        var rows = List.of(
                dateRow(2, "101", tomorrow, "14:00", "15:00", "批量导入课程"));
        var payload = Map.of("importType", "DATE", "fileName", "date.xlsx", "rows", rows);

        String response = mockMvc.perform(post("/api/v1/admin/schedule-imports/confirm")
                        .with(csrf()).contentType(MediaType.APPLICATION_JSON).content(body(payload)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.successCount").value(1))
                .andReturn().getResponse().getContentAsString();
        String batchId = objectMapper.readTree(response).at("/data/batchId").asText();

        Integer blockCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM resource_block WHERE resource_id = 101 AND block_type = 'TEACHING'",
                Integer.class);
        org.junit.jupiter.api.Assertions.assertEquals(1, blockCount);
        Integer traced = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM resource_block WHERE source_batch_id = ?", Integer.class, Long.parseLong(batchId));
        org.junit.jupiter.api.Assertions.assertEquals(1, traced);

        Integer successCount = jdbcTemplate.queryForObject(
                "SELECT success_count FROM schedule_import_batch WHERE id = ?",
                Integer.class, Long.parseLong(batchId));
        Integer errorCount = jdbcTemplate.queryForObject(
                "SELECT error_count FROM schedule_import_batch WHERE id = ?",
                Integer.class, Long.parseLong(batchId));
        Integer pendingCount = jdbcTemplate.queryForObject(
                "SELECT pending_count FROM schedule_import_batch WHERE id = ?",
                Integer.class, Long.parseLong(batchId));
        org.junit.jupiter.api.Assertions.assertEquals(1, successCount);
        org.junit.jupiter.api.Assertions.assertEquals(0, errorCount);
        org.junit.jupiter.api.Assertions.assertEquals(0, pendingCount);
        mockMvc.perform(get("/api/v1/admin/schedule-imports/" + batchId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.fileName").value("date.xlsx"))
                .andExpect(jsonPath("$.data.successCount").value(1));
    }

    @Test
    void weeklyPreviewExpandsByWeekdayAndPeriod() throws Exception {
        var periods = List.of(
                Map.of("period", 1, "startTime", "08:00", "endTime", "08:45"),
                Map.of("period", 2, "startTime", "08:55", "endTime", "09:40"));
        var config = Map.of("firstWeekStartDate", "2026-09-07", "periods", periods);
        var row = Map.of("rowNumber", 2, "resourceId", "101", "weeks", "1,3",
                "weekday", 2, "periodStart", 1, "periodEnd", 2, "note", "高等数学");
        var payload = Map.of("importType", "WEEKLY", "fileName", "weekly.csv",
                "config", config, "rows", List.of(row));

        String response = mockMvc.perform(post("/api/v1/admin/schedule-imports/preview")
                        .with(csrf()).contentType(MediaType.APPLICATION_JSON).content(body(payload)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.summary.total").value(2))
                .andExpect(jsonPath("$.data.summary.ready").value(2))
                .andReturn().getResponse().getContentAsString();

        var starts = objectMapper.readTree(response).at("/data/items").findValuesAsText("startAt");
        org.junit.jupiter.api.Assertions.assertTrue(starts.stream().anyMatch(s -> s.startsWith("2026-09-08")));
        org.junit.jupiter.api.Assertions.assertTrue(starts.stream().anyMatch(s -> s.startsWith("2026-09-22")));
    }

    @Test
    void weeklyPreviewRejectsInvalidWeekAndPeriod() throws Exception {
        var periods = List.of(Map.of("period", 1, "startTime", "08:00", "endTime", "08:45"));
        var config = Map.of("firstWeekStartDate", "2026-09-07", "periods", periods);
        var badWeek = Map.of("rowNumber", 2, "resourceId", "101", "weeks", "abc",
                "weekday", 1, "periodStart", 1, "periodEnd", 1, "note", "周次非法");
        var badPeriod = Map.of("rowNumber", 3, "resourceId", "101", "weeks", "1",
                "weekday", 1, "periodStart", 9, "periodEnd", 9, "note", "节次未配置");
        var payload = Map.of("importType", "WEEKLY", "fileName", "weekly.csv",
                "config", config, "rows", List.of(badWeek, badPeriod));

        mockMvc.perform(post("/api/v1/admin/schedule-imports/preview")
                        .with(csrf()).contentType(MediaType.APPLICATION_JSON).content(body(payload)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.summary.error").value(2))
                .andExpect(jsonPath("$.data.items[?(@.rowNumber == 2 && @.status == 'ERROR')]").exists())
                .andExpect(jsonPath("$.data.items[?(@.rowNumber == 3 && @.status == 'ERROR')]").exists());
    }

    @Test
    @WithMockUser(username = "student01")
    void studentCannotImport() throws Exception {
        var payload = Map.of("importType", "DATE", "fileName", "x.csv", "rows", List.of());
        mockMvc.perform(post("/api/v1/admin/schedule-imports/preview")
                        .with(csrf()).contentType(MediaType.APPLICATION_JSON).content(body(payload)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    }

    @Test
    @WithAnonymousUser
    void anonymousIsRejected() throws Exception {
        mockMvc.perform(get("/api/v1/admin/schedule-imports/1"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("AUTH_REQUIRED"));
    }

    @Test
    void malformedDateTimesAndWeeklyPeriodsAreReportedAsRowErrors() throws Exception {
        String date = LocalDate.now(ZONE).plusDays(1).toString();
        var payload = Map.of("importType", "DATE", "fileName", "bad.csv", "rows", List.of(
                dateRow(2, "101", date, "bad-time", "10:00", "错误时间"),
                dateRow(3, "101", date, "24:00", "10:00", "非法小时"),
                dateRow(4, "101", date, "2026-invalidT00", "10:00", "错误日期时间")));
        mockMvc.perform(post("/api/v1/admin/schedule-imports/preview").with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(body(payload)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.summary.error").value(3));
        var weekly = Map.of("importType", "WEEKLY", "fileName", "bad-week.csv",
                "config", Map.of("firstWeekStartDate", "2026-09-07", "periods",
                        List.of(Map.of("period", 1, "startTime", "25:00", "endTime", "26:00"))),
                "rows", List.of(Map.of("resourceId", "101", "weeks", "1", "weekday", 1,
                        "periodStart", 1, "periodEnd", 1)));
        mockMvc.perform(post("/api/v1/admin/schedule-imports/preview").with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(body(weekly)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.summary.error").value(1));
    }

    @Test
    void confirmRechecksDisabledMissingAndNullRowsWithoutWriting() throws Exception {
        String date = LocalDate.now(ZONE).plusDays(1).toString();
        var valid = dateRow(2, "101", date, "14:00", "15:00", "课程");
        var preview = Map.of("importType", "DATE", "fileName", "test.csv", "rows", List.of(valid));
        mockMvc.perform(post("/api/v1/admin/schedule-imports/preview").with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(body(preview)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.summary.ready").value(1));
        jdbcTemplate.update("UPDATE resource SET enabled=FALSE WHERE id=101");
        var confirm = Map.of("importType", "DATE", "fileName", "test.csv", "rows",
                java.util.Arrays.asList(valid, null, dateRow(4, "999999", date, "14:00", "15:00", "不存在")));
        mockMvc.perform(post("/api/v1/admin/schedule-imports/confirm").with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(body(confirm)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.successCount").value(0))
                .andExpect(jsonPath("$.data.errorCount").value(3));
        org.assertj.core.api.Assertions.assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM resource_block", Integer.class)).isZero();
    }

    @Test
    void invalidBatchMetadataReturnsBadRequestWithoutCreatingBatch() throws Exception {
        mockMvc.perform(post("/api/v1/admin/schedule-imports/confirm").with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("{\"rows\":[]}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_ARGUMENT"));
        org.assertj.core.api.Assertions.assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM schedule_import_batch", Integer.class)).isZero();
    }

    @Test
    void importWaitsForResourceLockAndRechecksConcurrentDisable() throws Exception {
        String date = LocalDate.now(ZONE).plusDays(1).toString();
        String payload = body(Map.of("importType", "DATE", "fileName", "locked.csv", "rows",
                List.of(dateRow(2, "101", date, "14:00", "15:00", "课程"))));
        var pool = java.util.concurrent.Executors.newSingleThreadExecutor();
        var started = new java.util.concurrent.CountDownLatch(1);
        try (var connection = jdbcTemplate.getDataSource().getConnection()) {
            connection.setAutoCommit(false);
            try (var statement = connection.createStatement()) {
                statement.executeQuery("SELECT id FROM resource WHERE id=101 FOR UPDATE").close();
                var future = pool.submit(() -> {
                    started.countDown();
                    return mockMvc.perform(post("/api/v1/admin/schedule-imports/confirm")
                            .with(org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors
                                    .user("admin01").roles("RESOURCE_ADMIN"))
                            .with(csrf()).contentType(MediaType.APPLICATION_JSON).content(payload))
                            .andReturn().getResponse();
                });
                org.assertj.core.api.Assertions.assertThat(started.await(5, java.util.concurrent.TimeUnit.SECONDS)).isTrue();
                org.assertj.core.api.Assertions.assertThatThrownBy(() -> future.get(700, java.util.concurrent.TimeUnit.MILLISECONDS))
                        .isInstanceOf(java.util.concurrent.TimeoutException.class);
                statement.executeUpdate("UPDATE resource SET enabled=FALSE WHERE id=101");
                connection.commit();
                var response = future.get(15, java.util.concurrent.TimeUnit.SECONDS);
                org.assertj.core.api.Assertions.assertThat(response.getStatus()).isEqualTo(200);
                org.assertj.core.api.Assertions.assertThat(objectMapper.readTree(response.getContentAsString())
                        .at("/data/successCount").asInt()).isZero();
                org.assertj.core.api.Assertions.assertThat(jdbcTemplate.queryForObject(
                        "SELECT COUNT(*) FROM resource_block", Integer.class)).isZero();
            } finally {
                connection.rollback();
            }
        } finally {
            pool.shutdownNow();
        }
    }
}
