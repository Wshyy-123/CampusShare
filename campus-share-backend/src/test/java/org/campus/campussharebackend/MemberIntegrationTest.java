package org.campus.campussharebackend;

import java.time.LocalDateTime;
import org.campus.campussharebackend.support.BookingClockTestBase;
import org.junit.jupiter.api.Test;
import org.springframework.security.test.context.support.WithMockUser;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.mockito.Mockito.when;

@WithMockUser(username="student01")
class MemberIntegrationTest extends BookingClockTestBase {
    @Test void favoritesArePrivateAndIdempotent() throws Exception {
        for(int i=0;i<2;i++) mockMvc.perform(put("/api/v1/favorites/201").with(csrf())).andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/favorites")).andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0]").value("201"));
        mockMvc.perform(get("/api/v1/favorites").with(user("teacher01"))).andExpect(jsonPath("$.data.length()").value(0));
        mockMvc.perform(delete("/api/v1/favorites/201").with(csrf())).andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/favorites")).andExpect(jsonPath("$.data.length()").value(0));
    }

    @Test void pointsAndAppeal() throws Exception {
        var now=tomorrowAt(8, 0);
        long id=insertReservation(1,101,"missing",now.minusHours(4),now.minusHours(3),"CANCELLED","NO_SHOW",null);
        jdbcTemplate.update("INSERT INTO violation_record(user_id,reservation_id,violation_type,occurred_at) VALUES(1,?,'NO_SHOW',?)",id,now.minusHours(3));
        long used=insertReservation(1,201,"used",now.minusHours(2),now.minusHours(1),"COMPLETED",null,now.minusHours(2));
        jdbcTemplate.update("INSERT INTO reservation_event(reservation_id,event_type,occurred_at,request_id,reason) VALUES(?,'COMPLETED',?,'test','OK')",used,now.minusHours(1));
        long v=jdbcTemplate.queryForObject("SELECT id FROM violation_record WHERE reservation_id=?",Long.class,id);
        String appeal="/api/v1/credit/"+v+"/appeal",review="/api/v1/admin/credit/"+v+"/review";
        String body=objectMapper.writeValueAsString(java.util.Map.of("text","闸机故障","approve",true));
        mockMvc.perform(get("/api/v1/credit")).andExpect(jsonPath("$.data.score").value(97));
        mockMvc.perform(post(appeal).with(user("student02")).with(csrf()).contentType(APPLICATION_JSON).content(body)).andExpect(status().isNotFound());
        mockMvc.perform(post(appeal).with(csrf()).contentType(APPLICATION_JSON).content(body)).andExpect(status().isOk());
        mockMvc.perform(post(appeal).with(csrf()).contentType(APPLICATION_JSON).content(body)).andExpect(status().isConflict());
        mockMvc.perform(post(review).with(csrf()).contentType(APPLICATION_JSON).content(body)).andExpect(status().isForbidden());
        var admin=user("admin01").roles("RESOURCE_ADMIN");
        mockMvc.perform(get("/api/v1/admin/credit").with(admin)).andExpect(jsonPath("$.data.records[0].decision").value("PENDING"));
        mockMvc.perform(post(review).with(admin).with(csrf()).contentType(APPLICATION_JSON).content(body)).andExpect(status().isOk());
        mockMvc.perform(post(review).with(admin).with(csrf()).contentType(APPLICATION_JSON).content(body)).andExpect(status().isConflict());
        mockMvc.perform(get("/api/v1/credit")).andExpect(jsonPath("$.data.score").value(100))
                .andExpect(jsonPath("$.data.records[0].decision").value("APPROVED"));
        mockMvc.perform(get("/api/v1/reservations/dashboard")).andExpect(jsonPath("$.data.incidents.length()").value(0));
    }

    @Test void threeDaySuspensionExpiresAndExistingBookingRemainsAccessible() throws Exception {
        var now = tomorrowAt(8, 0);
        addViolations(now.minusDays(3).plusMinutes(1), 4);
        long existing = insertReservation(1, 201, "existing", now.plusHours(1), now.plusHours(2),
                "RESERVED", null, null);
        mockMvc.perform(get("/api/v1/credit")).andExpect(jsonPath("$.data.score").value(80))
                .andExpect(jsonPath("$.data.suspendedUntil").value(iso(now.plusMinutes(1))));
        create(201, now.plusHours(1), "existing").andExpect(status().isOk())
                .andExpect(jsonPath("$.data.reservationId").value(Long.toString(existing)));
        create(401, now.plusHours(3), "three-day-test").andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("BOOKING_SUSPENDED"));
        when(bookingClock.instant()).thenReturn(now.plusMinutes(1).atZone(ZONE).toInstant());
        mockMvc.perform(get("/api/v1/credit")).andExpect(jsonPath("$.data.score").value(80))
                .andExpect(jsonPath("$.data.suspendedUntil").isEmpty());
        create(401, now.plusHours(3), "three-day-test").andExpect(status().isCreated());
    }

    @Test void sevenDaySuspensionEnforcesAllResourceTypesAndAppealCanShortenIt() throws Exception {
        var now = tomorrowAt(8, 0);
        long last = addViolations(now.minusDays(4), 6);
        mockMvc.perform(get("/api/v1/credit")).andExpect(jsonPath("$.data.suspendedUntil").value(iso(now.plusDays(3))));
        for (long resource : new long[]{101, 201, 401}) {
            var start = resource == 101 ? now.toLocalDate().atStartOfDay() : now.plusHours(3);
            create(resource, start, "blocked-" + resource).andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.code").value("BOOKING_SUSPENDED"));
        }
        String reason = objectMapper.writeValueAsString(java.util.Map.of("text", "撤销误判", "approve", true));
        mockMvc.perform(post("/api/v1/credit/" + last + "/appeal").with(csrf())
                .contentType(APPLICATION_JSON).content(reason)).andExpect(status().isOk());
        mockMvc.perform(post("/api/v1/admin/credit/" + last + "/review").with(csrf())
                .with(user("admin01").roles("RESOURCE_ADMIN")).contentType(APPLICATION_JSON).content(reason))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/credit")).andExpect(jsonPath("$.data.score").value(75))
                .andExpect(jsonPath("$.data.suspendedUntil").isEmpty());
        create(201, now.plusHours(3), "after-appeal").andExpect(status().isCreated());
    }

    @Test void exactEightyFiveDoesNotSuspend() throws Exception {
        var now = tomorrowAt(8, 0);
        addViolations(now.minusHours(1), 3);
        mockMvc.perform(get("/api/v1/credit")).andExpect(jsonPath("$.data.score").value(85))
                .andExpect(jsonPath("$.data.suspendedUntil").isEmpty());
        create(201, now.plusHours(2), "exact-85").andExpect(status().isCreated());
    }

    private long addViolations(LocalDateTime latest, int count) {
        long violation = 0;
        for (int i = count - 1; i >= 0; i--) {
            var time = latest.minusMinutes(i);
            long reservation = insertReservation(1, 101, "miss-" + i, time.minusHours(1), time,
                    "CANCELLED", "NO_SHOW", null);
            jdbcTemplate.update("INSERT INTO violation_record(user_id,reservation_id,violation_type,occurred_at) VALUES(1,?,'NO_SHOW',?)",
                    reservation, time);
            violation = jdbcTemplate.queryForObject("SELECT id FROM violation_record WHERE reservation_id=?",
                    Long.class, reservation);
        }
        return violation;
    }

    private org.springframework.test.web.servlet.ResultActions create(long resource, LocalDateTime start, String key) throws Exception {
        var end = resource == 101 ? start.plusDays(1) : start.plusHours(1);
        return mockMvc.perform(post("/api/v1/reservations").with(csrf()).contentType(APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(java.util.Map.of("resourceId", Long.toString(resource),
                        "startTime", iso(start), "endTime", iso(end), "clientRequestId", key))));
    }
}
