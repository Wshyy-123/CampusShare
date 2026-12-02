package org.campus.campussharebackend.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDate;
import org.campus.campussharebackend.support.IntegrationTestBase;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithAnonymousUser;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.context.TestPropertySource;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

@WithAnonymousUser
@TestPropertySource(properties = "campusshare.integration.api-key=demo-integration-key")
class ScheduleExchangeIntegrationTest extends IntegrationTestBase {

    private static final String KEY = "demo-integration-key";
    private static final String PATH = "/api/v1/integration/schedules";

    @org.junit.jupiter.api.BeforeEach
    void resetExchangeBatches() {
        jdbcTemplate.update("DELETE FROM schedule_exchange_batch");
    }

    private ResultActions exchange(String body, String key) throws Exception {
        var request = post(PATH).contentType(MediaType.APPLICATION_JSON).content(body);
        if (key != null) request = request.header("X-API-Key", key);
        return mockMvc.perform(request);
    }

    private String body(String batchId, String date, String start, String end) {
        return """
                {"batchId":"%s","source":"教务系统","courses":[
                  {"unitLabel":"A-01","date":"%s","startTime":"%s","endTime":"%s",
                   "courseName":"高等数学","teacher":"王老师","className":"计科2401"}
                ]}
                """.formatted(batchId, date, start, end);
    }

    private int blockCount() {
        Integer value = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM resource_block WHERE block_type = 'TEACHING'", Integer.class);
        return value == null ? 0 : value;
    }

    @Test
    void acceptsValidBatchWithoutSessionOrCsrf() throws Exception {
        String date = LocalDate.now().plusDays(1).toString();
        exchange(body("batch-ok-001", date, "09:00", "10:00"), KEY)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("OK"))
                .andExpect(jsonPath("$.data.batchId").value("batch-ok-001"))
                .andExpect(jsonPath("$.data.acceptedCount").value(1))
                .andExpect(jsonPath("$.data.duplicate").value(false))
                .andExpect(jsonPath("$.data.scheduleIds.length()").value(1));
        assertThat(blockCount()).isEqualTo(1);
    }

    @Test
    void rejectsMissingOrWrongApiKey() throws Exception {
        String date = LocalDate.now().plusDays(1).toString();
        exchange(body("batch-auth-001", date, "09:00", "10:00"), null)
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_API_KEY"));
        exchange(body("batch-auth-002", date, "09:00", "10:00"), "wrong-key")
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_API_KEY"));
        assertThat(blockCount()).isZero();
    }

    @Test
    void reportsFieldLevelErrors() throws Exception {
        String date = LocalDate.now().plusDays(1).toString();
        exchange("""
                {"batchId":"batch-field-001","courses":[{"date":"%s","startTime":"09:00","endTime":"10:00","courseName":"高数","teacher":"王老师"}]}
                """.formatted(date), KEY)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_ARGUMENT"))
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("unitLabel")));

        exchange(body("batch-field-002", "2026/13/01", "09:00", "10:00"), KEY)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("date")));

        exchange(body("batch-field-003", date, "10:00", "09:00"), KEY)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("时间区间")));
        assertThat(blockCount()).isZero();
    }

    @Test
    void repeatedBatchIsIdempotentAndDifferentContentConflicts() throws Exception {
        String date = LocalDate.now().plusDays(1).toString();
        String payload = body("batch-idem-001", date, "11:00", "12:00");
        exchange(payload, KEY)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.duplicate").value(false));
        exchange(payload, KEY)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.duplicate").value(true))
                .andExpect(jsonPath("$.data.acceptedCount").value(1));
        assertThat(blockCount()).isEqualTo(1);

        exchange("""
                {"batchId":"batch-idem-001","courses":[{"unitLabel":"A-01","date":"%s","startTime":"13:00","endTime":"14:00","courseName":"大学物理","teacher":"李老师"}]}
                """.formatted(date), KEY)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("IDEMPOTENCY_CONFLICT"));
        assertThat(blockCount()).isEqualTo(1);
    }

    @Test
    void newBatchWithOverlappingTimeConflictsWithExistingTeachingBlock() throws Exception {
        String date = LocalDate.now().plusDays(1).toString();
        exchange(body("batch-conflict-001", date, "14:00", "15:00"), KEY)
                .andExpect(status().isOk());
        exchange(body("batch-conflict-002", date, "14:30", "15:30"), KEY)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("SCHEDULE_CONFLICT"));
        assertThat(blockCount()).isEqualTo(1);
    }

    @Test
    void ambiguousUnitLabelRequiresLocation() throws Exception {
        String date = LocalDate.now().plusDays(1).toString();
        exchange("""
                {"batchId":"batch-ambiguous-001","courses":[{"unitLabel":"1号场","date":"%s","startTime":"16:00","endTime":"17:00","courseName":"体育","teacher":"赵老师"}]}
                """.formatted(date), KEY)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("RESOURCE_AMBIGUOUS"));
        assertThat(blockCount()).isZero();
    }

    @Test
    void wholeBatchRollsBackWhenOneCourseFails() throws Exception {
        String date = LocalDate.now().plusDays(1).toString();
        exchange("""
                {"batchId":"batch-rollback-001","courses":[
                  {"unitLabel":"A-01","date":"%s","startTime":"18:00","endTime":"19:00","courseName":"高数","teacher":"王老师"},
                  {"unitLabel":"A-01","date":"bad-date","startTime":"19:00","endTime":"20:00","courseName":"物理","teacher":"李老师"}
                ]}
                """.formatted(date), KEY)
                .andExpect(status().isBadRequest());
        assertThat(blockCount()).isZero();
        assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM schedule_exchange_batch", Integer.class)).isZero();
    }

    @Test
    void concurrentRetriesWriteOnceAndAllReturnSuccess() throws Exception {
        String payload = body("batch-concurrent", LocalDate.now().plusDays(1).toString(), "11:00", "12:00");
        var ready = new CountDownLatch(3);
        var start = new CountDownLatch(1);
        var pool = Executors.newFixedThreadPool(3);
        try {
            java.util.concurrent.Callable<Integer> send = () -> {
                ready.countDown();
                if (!start.await(5, TimeUnit.SECONDS)) throw new IllegalStateException("barrier timeout");
                return exchange(payload, KEY).andReturn().getResponse().getStatus();
            };
            var first = pool.submit(send);
            var second = pool.submit(send);
            var third = pool.submit(send);
            assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
            start.countDown();
            assertThat(first.get(15, TimeUnit.SECONDS)).isEqualTo(200);
            assertThat(second.get(15, TimeUnit.SECONDS)).isEqualTo(200);
            assertThat(third.get(15, TimeUnit.SECONDS)).isEqualTo(200);
            assertThat(blockCount()).isEqualTo(1);
            assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM schedule_exchange_batch", Integer.class)).isEqualTo(1);
        } finally {
            start.countDown();
            pool.shutdownNow();
        }
    }
}
