package org.campus.campussharebackend;

import org.campus.campussharebackend.support.BookingClockTestBase;
import org.campus.campussharebackend.reservation.service.LibrarySpaces;
import org.springframework.beans.factory.annotation.Autowired;
import org.junit.jupiter.api.*;
import org.springframework.security.test.context.support.WithMockUser;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.mockito.Mockito.when;
import java.util.*;

@WithMockUser(username="student01")
class LibrarySpaceTest extends BookingClockTestBase {
    @Autowired LibrarySpaces service;
    @BeforeEach void setRoom(){jdbcTemplate.update("UPDATE resource SET resource_type='SEMINAR_2' WHERE id=401");}
    @AfterEach void restore(){jdbcTemplate.update("UPDATE resource SET resource_type='TENNIS' WHERE id=401");}
    private org.springframework.test.web.servlet.ResultActions create(int minutes,String... names)throws Exception {
        var start=tomorrowAt(8,10);
        return mockMvc.perform(post("/api/v1/reservations").with(csrf()).contentType(APPLICATION_JSON)
           .content(objectMapper.writeValueAsString(Map.of("resourceId","401","startTime",iso(start),
           "endTime",iso(start.plusMinutes(minutes)),"clientRequestId",UUID.randomUUID().toString(),"attendees",names))));
    }
    @Test void group()throws Exception{
        create(30,"student02").andExpect(status().isConflict());
        create(60).andExpect(status().isConflict());
        create(60,"student02").andExpect(status().isCreated());
        var id=jdbcTemplate.queryForObject("SELECT id FROM reservation",Long.class);
        mockMvc.perform(get("/api/v1/library/spaces").with(user("student02"))).andExpect(jsonPath("$.data.items[0].required").value(2));
        service.attend(id,1,401,false);
        service.attend(id,1,401,false);
        Assertions.assertEquals("RESERVED",service.list(1,false).getFirst().state());
        service.attend(id,2,401,false);
        Assertions.assertEquals("CHECKED_IN",service.list(1,false).getFirst().state());
    }
    @Test void miss()throws Exception{
        create(60,"student02").andExpect(status().isCreated());
        var id=jdbcTemplate.queryForObject("SELECT id FROM reservation",Long.class);
        when(bookingClock.instant()).thenReturn(tomorrowAt(8,25).atZone(ZONE).toInstant());
        service.expire(id);service.expire(id);
        Assertions.assertEquals(1,jdbcTemplate.queryForObject("SELECT COUNT(*) FROM violation_record",Integer.class));
    }
    @Test void suspensionOnlyAfterThreeAndRemovedAfterAppeal() {
        var now=tomorrowAt(8,0);
        for(int i=1;i<=3;i++){
            var id=insertReservation(1,401,"multi-"+i,now.minusDays(i),now.minusDays(i).plusHours(1),"CANCELLED","NO_SHOW",null);
            jdbcTemplate.update("INSERT INTO violation_record(user_id,reservation_id,violation_type,occurred_at) VALUES (1,?,'MULTI_NO_SHOW',?)",id,now.minusDays(i));
            if(i<3) Assertions.assertNull(service.suspendedUntil(1));
        }
        Assertions.assertEquals(now.plusDays(6),service.suspendedUntil(1));
        jdbcTemplate.update("INSERT INTO credit_appeal(violation_id,explanation,submitted_at,decision) SELECT MIN(id),'test',?,'APPROVED' FROM violation_record",now);
        Assertions.assertNull(service.suspendedUntil(1));
    }
    @Test void career()throws Exception{
        jdbcTemplate.update("UPDATE resource SET resource_type='CAREER_ROOM' WHERE id=401");
        create(60).andExpect(status().isConflict());
        var start=tomorrowAt(8,10);
        var bytes=new java.io.ByteArrayOutputStream();
        javax.imageio.ImageIO.write(new java.awt.image.BufferedImage(8,8,1),"png",bytes);
        mockMvc.perform(post("/api/v1/reservations").with(csrf()).contentType(APPLICATION_JSON)
           .content(objectMapper.writeValueAsString(Map.of("resourceId","401","startTime",iso(start),
           "endTime",iso(start.plusHours(1)),"clientRequestId","proof","proof",Base64.getEncoder().encodeToString(bytes.toByteArray())))))
           .andExpect(status().isCreated());
        var id=jdbcTemplate.queryForObject("SELECT id FROM reservation",Long.class);
        Assertions.assertEquals("PENDING",service.list(4,true).getFirst().review());
        mockMvc.perform(get("/api/v1/admin/library/spaces/"+id+"/proof")).andExpect(status().isForbidden());
        mockMvc.perform(get("/api/v1/admin/library/spaces/"+id+"/proof").with(user("admin01").roles("RESOURCE_ADMIN")))
           .andExpect(status().isOk());
        service.review(id,4,true,"ok");
        service.attend(id,1,401,false);
        Assertions.assertEquals("CHECKED_IN",service.list(1,false).getFirst().state());
    }
    @Test void pod()throws Exception{
        jdbcTemplate.update("UPDATE resource SET resource_type='QUIET_POD' WHERE id=401");
        create(30).andExpect(status().isCreated());
        var id=jdbcTemplate.queryForObject("SELECT id FROM reservation",Long.class);
        Assertions.assertThrows(RuntimeException.class,()->service.attend(id,1,401,false));
        service.attend(id,1,401,true);
        Assertions.assertEquals("CHECKED_IN",service.list(1,false).getFirst().state());
    }
}
