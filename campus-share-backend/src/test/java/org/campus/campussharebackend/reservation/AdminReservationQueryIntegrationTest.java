package org.campus.campussharebackend.reservation;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDateTime;
import org.campus.campussharebackend.support.BookingClockTestBase;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;

@WithMockUser(username = "admin01", roles = "RESOURCE_ADMIN")
class AdminReservationQueryIntegrationTest extends BookingClockTestBase {

    @Test
    void adminListsReservationsAndFiltersByLocationAndDate() throws Exception {
        LocalDateTime start = tomorrowAt(10, 0);
        mockMvc.perform(post("/api/v1/reservations").with(csrf())
                        .with(user("student01"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"resourceId":"101","startTime":"%s","endTime":"%s","clientRequestId":"admin-query-001"}
                                """.formatted(iso(start), iso(start.plusHours(1)))))
                .andExpect(status().isCreated());

        mockMvc.perform(get("/api/v1/admin/reservations").param("location", "图书馆"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(1))
                .andExpect(jsonPath("$.data.items[0].userAccount").value("student01"))
                .andExpect(jsonPath("$.data.items[0].resourceName").isString())
                .andExpect(jsonPath("$.data.items[0].status").value("RESERVED"));

        String day = start.toLocalDate().toString();
        mockMvc.perform(get("/api/v1/admin/reservations").param("date", day))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(1));
        mockMvc.perform(get("/api/v1/admin/reservations")
                        .param("date", start.toLocalDate().plusDays(1).toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(0));
        mockMvc.perform(get("/api/v1/admin/reservations").param("location", "体育馆"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(0));
    }

    @Test
    @WithMockUser(username = "student01", roles = "STUDENT")
    void studentCannotQueryAdminReservations() throws Exception {
        mockMvc.perform(get("/api/v1/admin/reservations"))
                .andExpect(status().isForbidden());
    }
}
