package org.campus.campussharebackend.resource;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.campus.campussharebackend.support.IntegrationTestBase;
import java.time.LocalDate;
import java.time.ZoneId;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.test.context.support.WithAnonymousUser;
import org.springframework.security.test.context.support.WithMockUser;

@WithMockUser(username = "student01")
class ResourceIntegrationTest extends IntegrationTestBase {

    @Test
    void listsEnabledResourcesAndFiltersByType() throws Exception {
        mockMvc.perform(get("/api/v1/resources"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(4));
        mockMvc.perform(get("/api/v1/resources").param("type", "LIBRARY_SEAT"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(2));
        mockMvc.perform(get("/api/v1/resources").param("location", "体育馆"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(1));
    }

    @AfterEach
    void cleanupZoneFixtures() {
        jdbcTemplate.update("DELETE FROM resource WHERE id BETWEEN 9001 AND 9008");
    }

    private void seedZoneFixtures() {
        jdbcTemplate.update("""
                INSERT INTO resource (id, name, location, resource_type, unit_label, enabled, building, area, floor)
                VALUES (9001, '一号教学楼 A101 教室', '一号教学楼·东区', 'CLASSROOM', 'CLS-A101', TRUE, '一号教学楼', '东区', 1),
                       (9002, '一号教学楼 A201 教室', '一号教学楼·东区', 'CLASSROOM', 'CLS-A201', TRUE, '一号教学楼', '东区', 2),
                       (9003, '一号教学楼 A1001 教室', '一号教学楼·东区', 'CLASSROOM', 'CLS-A1001', TRUE, '一号教学楼', '东区', 10),
                       (9004, '二号教学楼 B101 教室', '二号教学楼·西区', 'CLASSROOM', 'CLS-B101', TRUE, '二号教学楼', '西区', 1),
                       (9005, '二号教学楼 B201 教室', '二号教学楼·西区', 'CLASSROOM', 'CLS-B201', TRUE, '二号教学楼', '西区', 2),
                       (9006, '图书馆二楼 靠窗 C01 座', '图书馆二楼·靠窗', 'LIBRARY_SEAT', 'LIB-C01', TRUE, '图书馆', '靠窗', 2),
                       (9007, '体育馆 羽毛球 3 号场', '体育馆·羽毛球区', 'BADMINTON', 'BDM-03', TRUE, '体育馆', '羽毛球区', 1),
                       (9008, '体育馆 乒乓球 1 号桌', '体育馆·乒乓球区', 'TABLE_TENNIS', 'TBL-01', TRUE, '体育馆', '乒乓球区', 1)
                """);
    }

    @Test
    void filtersClassroomsByBuildingAndSortsFloorsNumerically() throws Exception {
        seedZoneFixtures();
        mockMvc.perform(get("/api/v1/resources")
                        .param("type", "CLASSROOM").param("building", "一号教学楼"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(3))
                .andExpect(jsonPath("$.data[0].resourceId").value("9001"))
                .andExpect(jsonPath("$.data[0].floor").value(1))
                .andExpect(jsonPath("$.data[1].resourceId").value("9002"))
                .andExpect(jsonPath("$.data[1].floor").value(2))
                .andExpect(jsonPath("$.data[2].resourceId").value("9003"))
                .andExpect(jsonPath("$.data[2].floor").value(10))
                .andExpect(jsonPath("$.data[0].building").value("一号教学楼"))
                .andExpect(jsonPath("$.data[0].area").value("东区"));
    }

    @Test
    void filtersByAreaAndFloorWithinBuilding() throws Exception {
        seedZoneFixtures();
        mockMvc.perform(get("/api/v1/resources")
                        .param("type", "CLASSROOM")
                        .param("building", "二号教学楼")
                        .param("area", "西区")
                        .param("floor", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].resourceId").value("9005"));
    }

    @Test
    void filtersLibrarySeatsByFloorAndArea() throws Exception {
        seedZoneFixtures();
        mockMvc.perform(get("/api/v1/resources")
                        .param("type", "LIBRARY_SEAT").param("floor", "2").param("area", "靠窗"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].resourceId").value("9006"));
    }

    @Test
    void filtersSportsByResourceType() throws Exception {
        seedZoneFixtures();
        mockMvc.perform(get("/api/v1/resources").param("type", "BADMINTON"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(2))
                .andExpect(jsonPath("$.data[?(@.resourceId == '9007')]").exists())
                .andExpect(jsonPath("$.data[?(@.resourceId == '9008')]").doesNotExist());
    }

    @Test
    void returnsAvailabilityForDate() throws Exception {
        String date = LocalDate.now(ZoneId.of("Asia/Shanghai")).plusDays(1).toString();
        mockMvc.perform(get("/api/v1/resources/101/availability").param("date", date))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.resource.resourceId").value("101"))
                .andExpect(jsonPath("$.data.date").value(date))
                .andExpect(jsonPath("$.data.openings.length()").value(1))
                .andExpect(jsonPath("$.data.blocks.length()").value(0))
                .andExpect(jsonPath("$.data.reservations.length()").value(0));
    }

    @Test
    void availabilityShowsTeachingBlock() throws Exception {
        String date = LocalDate.now(ZoneId.of("Asia/Shanghai")).plusDays(1).toString();
        seedTeachingBlock(201, tomorrowAt(10, 0), tomorrowAt(12, 0));
        mockMvc.perform(get("/api/v1/resources/201/availability").param("date", date))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.blocks.length()").value(1))
                .andExpect(jsonPath("$.data.blocks[0].blockType").value("TEACHING"));
    }

    @Test
    void unknownResourceIsNotFound() throws Exception {
        mockMvc.perform(get("/api/v1/resources/999999"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("RESOURCE_NOT_FOUND"));
    }

    @Test
    @WithAnonymousUser
    void requiresAuthentication() throws Exception {
        mockMvc.perform(get("/api/v1/resources"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("AUTH_REQUIRED"));
    }
}
