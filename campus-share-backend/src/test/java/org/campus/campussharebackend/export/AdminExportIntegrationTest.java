package org.campus.campussharebackend.export;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import org.campus.campussharebackend.support.BookingClockTestBase;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MvcResult;

@WithMockUser(username = "admin01", roles = "RESOURCE_ADMIN")
class AdminExportIntegrationTest extends BookingClockTestBase {

    @Test
    void exportsReservationsAsCsvWithBomAndAllRows() throws Exception {
        LocalDateTime start = tomorrowAt(10, 0);
        insertReservation(1, 201, "export-1", start, start.plusHours(1), "RESERVED", null, null);
        insertReservation(1, 201, "export-2", start.plusHours(2), start.plusHours(3), "RESERVED", null, null);
        insertReservation(2, 101, "export-3", start, start.plusHours(1), "CANCELLED", "USER_CANCEL", null);

        MvcResult result = mockMvc.perform(get("/api/v1/admin/exports/reservations").param("format", "csv"))
                .andExpect(status().isOk())
                .andReturn();

        byte[] bytes = result.getResponse().getContentAsByteArray();
        assertThat(bytes[0]).isEqualTo((byte) 0xEF);
        assertThat(bytes[1]).isEqualTo((byte) 0xBB);
        assertThat(bytes[2]).isEqualTo((byte) 0xBF);

        String csv = new String(bytes, StandardCharsets.UTF_8);
        assertThat(csv).contains("预约号,资源编号,资源名称");
        assertThat(csv).contains("student01");
        assertThat(csv).contains("student02");
        // 表头 1 行 + 3 条数据，验证没有分页上限截断
        assertThat(csv.split("\r\n")).hasSize(4);
    }

    @Test
    void exportsReservationsAsXlsx() throws Exception {
        LocalDateTime start = tomorrowAt(10, 0);
        insertReservation(1, 201, "export-xlsx", start, start.plusHours(1), "RESERVED", null, null);

        MvcResult result = mockMvc.perform(get("/api/v1/admin/exports/reservations").param("format", "xlsx"))
                .andExpect(status().isOk())
                .andReturn();

        assertThat(result.getResponse().getContentType())
                .startsWith("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
        byte[] bytes = result.getResponse().getContentAsByteArray();
        assertThat(bytes.length).isGreaterThan(1000);
        assertThat(new String(bytes, 0, 2, StandardCharsets.ISO_8859_1)).isEqualTo("PK");
    }

    @Test
    void exportsSchedulesAsCsvAndFiltersByDate() throws Exception {
        LocalDateTime start = tomorrowAt(9, 0);
        seedTeachingBlock(101, start, start.plusHours(1));

        MvcResult result = mockMvc.perform(get("/api/v1/admin/exports/schedules")
                        .param("format", "csv")
                        .param("date", start.toLocalDate().toString()))
                .andExpect(status().isOk())
                .andReturn();

        String csv = new String(result.getResponse().getContentAsByteArray(), StandardCharsets.UTF_8);
        assertThat(csv).contains("资源编号,日期,开始时间,结束时间,课程说明");
        // 只导出可回导的教学占用；开放时间不进入课表导出
        assertThat(csv).contains("101,");
        assertThat(csv).contains(",09:00,10:00,");
        assertThat(csv).doesNotContain("OPEN");
        assertThat(csv.split("\r\n")).hasSize(2);

        MvcResult empty = mockMvc.perform(get("/api/v1/admin/exports/schedules")
                        .param("format", "csv")
                        .param("date", start.toLocalDate().plusDays(10).toString()))
                .andExpect(status().isOk())
                .andReturn();
        assertThat(new String(empty.getResponse().getContentAsByteArray(), StandardCharsets.UTF_8)
                .split("\r\n")).hasSize(1);
    }

    @Test
    void invalidFormatReturns400() throws Exception {
        mockMvc.perform(get("/api/v1/admin/exports/reservations").param("format", "pdf"))
                .andExpect(status().isBadRequest());
    }

    @Test
    @WithMockUser(username = "student01", roles = "STUDENT")
    void studentCannotExport() throws Exception {
        mockMvc.perform(get("/api/v1/admin/exports/reservations").with(csrf()))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/v1/admin/exports/schedules").with(user("student01").roles("STUDENT")))
                .andExpect(status().isForbidden());
    }
}
