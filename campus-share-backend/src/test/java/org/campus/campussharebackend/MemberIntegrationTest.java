package org.campus.campussharebackend;

import java.time.LocalDateTime;
import org.campus.campussharebackend.support.IntegrationTestBase;
import org.junit.jupiter.api.Test;
import org.springframework.security.test.context.support.WithMockUser;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.springframework.http.MediaType.APPLICATION_JSON;

@WithMockUser(username="student01")
class MemberIntegrationTest extends IntegrationTestBase {
    @Test void favoritesArePrivateAndIdempotent() throws Exception {
        for(int i=0;i<2;i++) mockMvc.perform(put("/api/v1/favorites/201").with(csrf())).andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/favorites")).andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0]").value("201"));
        mockMvc.perform(get("/api/v1/favorites").with(user("teacher01"))).andExpect(jsonPath("$.data.length()").value(0));
        mockMvc.perform(delete("/api/v1/favorites/201").with(csrf())).andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/favorites")).andExpect(jsonPath("$.data.length()").value(0));
    }

    @Test void pointsAndAppeal() throws Exception {
        var now=LocalDateTime.now(ZONE);
        long id=insertReservation(1,101,"missing",now.minusHours(4),now.minusHours(3),"CANCELLED","NO_SHOW",null);
        jdbcTemplate.update("INSERT INTO violation_record(user_id,reservation_id,violation_type,occurred_at) VALUES(1,?,'NO_SHOW',?)",id,now.minusHours(3));
        long used=insertReservation(1,201,"used",now.minusHours(2),now.minusHours(1),"COMPLETED",null,now.minusHours(2));
        jdbcTemplate.update("INSERT INTO reservation_event(reservation_id,event_type,occurred_at,request_id,reason) VALUES(?,'COMPLETED',?,'test','OK')",used,now.minusHours(1));
        long v=jdbcTemplate.queryForObject("SELECT id FROM violation_record WHERE reservation_id=?",Long.class,id);
        String appeal="/api/v1/credit/"+v+"/appeal",review="/api/v1/admin/credit/"+v+"/review";
        String body=objectMapper.writeValueAsString(java.util.Map.of("text","闸机故障","approve",true));
        mockMvc.perform(get("/api/v1/credit")).andExpect(jsonPath("$.data.score").value(96));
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
}
