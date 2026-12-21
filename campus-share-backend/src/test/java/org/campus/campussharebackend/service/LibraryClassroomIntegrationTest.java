package org.campus.campussharebackend.service;

import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.*;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.*;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.ResultActions;
import org.campus.campussharebackend.support.IntegrationTestBase;
import org.campus.campussharebackend.lifecycle.LifecycleMapper;
import org.campus.campussharebackend.reservation.mapper.ReservationRepository;
import org.campus.campussharebackend.reservation.service.SeatNoShowService;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WithMockUser(username = "student01")
@Import(LibraryClassroomIntegrationTest.TimeConfig.class)
class LibraryClassroomIntegrationTest extends IntegrationTestBase {
    static final LocalDateTime NOW = LocalDate.now(ZONE).atTime(10, 0);
    @TestConfiguration static class TimeConfig {
        @Bean @Primary @Qualifier("lifecycleClock") Clock libraryClock() {
            return Clock.fixed(NOW.atZone(ZONE).toInstant(), ZONE);
        }
    }
    @Autowired CheckInService cards;
    @Autowired SeatNoShowService seats;
    @Autowired SportsNoShowService venues;
    @MockitoSpyBean ReservationRepository history;

    @AfterEach void restoreType() {
        org.campus.campussharebackend.reservation.service.LibraryGate.set(1,NOW,false);
        org.campus.campussharebackend.reservation.service.LibraryGate.set(2,NOW,false);
        jdbcTemplate.update("UPDATE resource SET resource_type='TENNIS' WHERE id=401"); }
    private long booking(long owner, long resource, String status, LocalDateTime start, LocalDateTime end) {
        long id = insertReservation(owner, resource, UUID.randomUUID().toString(), start, end, status, null,
                status.equals("CHECKED_IN") ? NOW.minusMinutes(1) : null);
        var accepted = NOW.minusMinutes(5);
        jdbcTemplate.update("UPDATE reservation SET accepted_at=?, arrival_deadline=? WHERE id=?", accepted, accepted.plusMinutes(30), id);
        return id;
    }
    private long seat(String status) { return booking(1, 101, status, NOW.minusMinutes(5), NOW.plusMinutes(55)); }
    private long classroom(String status, int start) {
        jdbcTemplate.update("UPDATE resource SET resource_type='CLASSROOM' WHERE id=401");
        return booking(1, 401, status, NOW.plusMinutes(start), NOW.plusMinutes(start+60));
    }
    private String state(long id) { return jdbcTemplate.queryForObject("SELECT status FROM reservation WHERE id=?", String.class, id); }
    private int events(long id) { return jdbcTemplate.queryForObject("SELECT COUNT(*) FROM reservation_event WHERE reservation_id=?", Integer.class, id); }
    private int violations() { return jdbcTemplate.queryForObject("SELECT COUNT(*) FROM violation_record", Integer.class); }
    private String payload(long seat) { return "{\"resourceId\":\"" + seat + "\",\"source\":\"CARD_SIMULATION\"}"; }
    private ResultActions card(long id, String direction, long resource) throws Exception {
        return mockMvc.perform(post("/api/v1/library/reservations/" + id + "/" + direction).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(payload(resource)));
    }
    private ResultActions cancel(long id) throws Exception {
        return mockMvc.perform(post("/api/v1/reservations/" + id + "/cancel").with(csrf()));
    }

    @Test void entryAndRepeatSaveOneCardEventWithoutTogglingExit() throws Exception {
        long id = seat("RESERVED");
        card(id,"check-in",101).andExpect(status().isOk()).andExpect(jsonPath("$.data.status").value("CHECKED_IN"));
        card(id,"check-in",101).andExpect(status().isOk());
        assertThat(events(id)).isEqualTo(1);
        assertThat(jdbcTemplate.queryForObject("SELECT reason FROM reservation_event WHERE reservation_id=?",String.class,id)).isEqualTo("CARD_SIMULATION_ENTRY:101");
        assertThat(jdbcTemplate.queryForObject("SELECT operator_id FROM reservation_event WHERE reservation_id=?",Long.class,id)).isEqualTo(1);
        assertThat(jdbcTemplate.queryForObject("SELECT check_out_at FROM reservation WHERE id=?",LocalDateTime.class,id)).isNull();
    }
    @Test void entryIsAllowedOneMillisecondBeforeDeadline() throws Exception {
        long id=seat("RESERVED"); var accepted=NOW.minusMinutes(30).plusNanos(1_000_000);
        jdbcTemplate.update("UPDATE reservation SET accepted_at=? WHERE id=?",accepted,id);
        card(id,"check-in",101).andExpect(status().isOk());
    }
    @Test void entryAtThirtyMinutesCannotBeatNoShowOrRestoreIt() throws Exception {
        long id=seat("RESERVED"); jdbcTemplate.update("UPDATE reservation SET accepted_at=? WHERE id=?",NOW.minusMinutes(30),id);
        card(id,"check-in",101).andExpect(status().isConflict());
        assertThat(seats.expire(new LifecycleMapper.Candidate(id,101))).isTrue();
        card(id,"check-in",101).andExpect(status().isConflict());
        assertThat(state(id)).isEqualTo("CANCELLED"); assertThat(events(id)).isEqualTo(1); assertThat(violations()).isEqualTo(1);
    }
    @Test void arrivalDeadlineUsesAcceptedTimeEvenIfStoredDeadlineIsWrong() throws Exception {
        long id=seat("RESERVED");
        jdbcTemplate.update("UPDATE reservation SET accepted_at=?, arrival_deadline=? WHERE id=?",NOW.minusMinutes(31),NOW.plusHours(1),id);
        card(id,"check-in",101).andExpect(status().isConflict()); assertThat(events(id)).isZero();
    }
    @Test void acceptedThirtyMinuteRuleDoesNotInventStartTimeRestriction() throws Exception {
        long id=booking(1,101,"RESERVED",NOW.plusMinutes(5),NOW.plusHours(1));
        card(id,"check-in",101).andExpect(status().isOk());
    }
    @Test void endedBookingCannotBeCheckedInEvenWithinThirtyMinutes() throws Exception {
        long id=booking(1,101,"RESERVED",NOW.minusMinutes(10),NOW);
        card(id,"check-in",101).andExpect(status().isConflict()); assertThat(events(id)).isZero();
    }
    @Test void ownershipAndSeatEvidenceAreRequired() throws Exception {
        long id=seat("RESERVED");
        card(id,"check-in",102).andExpect(status().isConflict());
        mockMvc.perform(post("/api/v1/library/reservations/"+id+"/check-in").with(user("student02")).with(csrf()).param("userId","1")
                .contentType(MediaType.APPLICATION_JSON).content(payload(101))).andExpect(status().isNotFound());
        assertThat(state(id)).isEqualTo("RESERVED");
    }
    @Test void payloadSourceSessionAndCsrfAreEnforced() throws Exception {
        long id=seat("RESERVED"); String path="/api/v1/library/reservations/"+id+"/check-in";
        mockMvc.perform(post(path).with(csrf()).contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isBadRequest());
        mockMvc.perform(post(path).with(csrf()).contentType(MediaType.APPLICATION_JSON).content("{\"resourceId\":\"101\",\"source\":\"QR\"}")).andExpect(status().isBadRequest());
        mockMvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content(payload(101))).andExpect(status().isForbidden());
        mockMvc.perform(post(path).with(anonymous()).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(payload(101))).andExpect(status().isUnauthorized());
        assertThat(events(id)).isZero();
    }
    @Test void sportsAndClassroomsCannotUseCardEntryOrExit() throws Exception {
        long sports=booking(1,201,"RESERVED",NOW,NOW.plusHours(1)); long room=classroom("RESERVED",0);
        card(sports,"check-in",201).andExpect(status().isConflict());card(room,"check-in",401).andExpect(status().isConflict());
        card(sports,"check-out",201).andExpect(status().isConflict());
    }
    @Test void disabledAndBlockedSeatsCannotEnter() throws Exception {
        long id=seat("RESERVED");jdbcTemplate.update("UPDATE resource SET enabled=false WHERE id=101");
        card(id,"check-in",101).andExpect(status().isConflict());jdbcTemplate.update("UPDATE resource SET enabled=true WHERE id=101");
        seedTeachingBlock(101,NOW,NOW.plusHours(1));card(id,"check-in",101).andExpect(status().isConflict());
    }
    @Test void exitImmediatelyCompletesAndRepeatDoesNotTouchLaterBooking() throws Exception {
        long id=seat("CHECKED_IN");
        card(id,"check-out",101).andExpect(status().isOk()).andExpect(jsonPath("$.data.status").value("COMPLETED"));
        long next=booking(2,101,"RESERVED",NOW.plusMinutes(1),NOW.plusHours(1));
        card(id,"check-out",101).andExpect(status().isOk());
        assertThat(events(id)).isEqualTo(1);assertThat(state(next)).isEqualTo("RESERVED"); assertThat(violations()).isZero();
        assertThat(jdbcTemplate.queryForObject("SELECT check_out_at FROM reservation WHERE id=?",LocalDateTime.class,id)).isEqualTo(NOW);
    }
    @Test void closedSeatCannotBeSignedOutLate() throws Exception {
        long overdue=booking(1,101,"CHECKED_IN",NOW.minusHours(2),NOW.minusHours(1));
        card(overdue,"check-out",101).andExpect(status().isConflict());
        cards.expireSeat(new LifecycleMapper.Candidate(overdue,101));
        assertThat(state(overdue)).isEqualTo("COMPLETED");
        assertThat(violations()).isOne();
        long reserved=seat("RESERVED");card(reserved,"check-out",101).andExpect(status().isConflict());
        long cancelled=seat("CANCELLED");card(cancelled,"check-out",101).andExpect(status().isConflict());
    }
    @Test void seatCancellationRequiresSharedAuthenticatedRoute() throws Exception {
        long id=seat("RESERVED");cancel(id).andExpect(status().isOk());
        mockMvc.perform(post("/api/v1/library/check-in").param("userId","1").with(csrf())).andExpect(status().isNotFound());
        mockMvc.perform(post("/api/v1/library/cancel").param("id",""+id).with(csrf())).andExpect(status().isNotFound());
        assertThat(state(id)).isEqualTo("CANCELLED"); assertThat(events(id)).isOne();
    }
    @Test void checkInProtectsAgainstTheSeatNoShowTask() throws Exception {
        long id=seat("RESERVED");card(id,"check-in",101).andExpect(status().isOk());
        jdbcTemplate.update("UPDATE reservation SET accepted_at=? WHERE id=?",NOW.minusHours(1),id);
        assertThat(seats.expire(new LifecycleMapper.Candidate(id,101))).isFalse();
        card(id,"check-in",101).andExpect(status().isOk()); assertThat(violations()).isZero();assertThat(events(id)).isEqualTo(1);
    }
    @Test void auditFailureRollsBackBothEntryAndExit() {
        long id=seat("RESERVED");
        doThrow(new IllegalStateException("audit unavailable")).when(history).insertEvent(eq(id),anyString(),any(),any(),anyString(),anyString());
        assertThatThrownBy(()->cards.enter(1,id,101)).isInstanceOf(IllegalStateException.class);assertThat(state(id)).isEqualTo("RESERVED");
        reset(history);cards.enter(1,id,101);
        doThrow(new IllegalStateException("audit unavailable")).when(history).insertEvent(eq(id),anyString(),any(),any(),anyString(),anyString());
        assertThatThrownBy(()->cards.leave(1,id,101)).isInstanceOf(IllegalStateException.class);assertThat(state(id)).isEqualTo("CHECKED_IN");
        reset(history);cards.leave(1,id,101);assertThat(events(id)).isEqualTo(2);
    }
    @Test void concurrentRepeatedEntryAndExitAreExactlyOnce() throws Exception {
        long id=seat("RESERVED");race(()->cards.enter(1,id,101),()->cards.enter(1,id,101));
        race(()->cards.leave(1,id,101),()->cards.leave(1,id,101));
        assertThat(state(id)).isEqualTo("COMPLETED");assertThat(events(id)).isEqualTo(2);assertThat(violations()).isZero();
    }
    @Test void deadlineEntryRacesSafelyWithNoShow() throws Exception {
        long id=seat("RESERVED");jdbcTemplate.update("UPDATE reservation SET accepted_at=? WHERE id=?",NOW.minusMinutes(30),id);
        race(()->{try{cards.enter(1,id,101);throw new AssertionError("late entry accepted");}catch(org.campus.campussharebackend.common.BusinessException ex){assertThat(ex.status()).isEqualTo(409);}},()->seats.expire(new LifecycleMapper.Candidate(id,101)));
        assertThat(state(id)).isEqualTo("CANCELLED");assertThat(events(id)).isEqualTo(1);assertThat(violations()).isEqualTo(1);
    }
    @Test void classroomCanCancelBeforeStartExactlyOnceWithoutPenalty() throws Exception {
        long id=classroom("RESERVED",1);cancel(id).andExpect(status().isOk()).andExpect(jsonPath("$.data.cancelReason").value("USER_CANCEL"));
        cancel(id).andExpect(status().isOk());assertThat(events(id)).isEqualTo(1);assertThat(violations()).isZero();
    }
    @Test void classroomCannotCancelAtStartOrAfterCheckIn() throws Exception {
        long at=classroom("RESERVED",0);cancel(at).andExpect(status().isConflict());
        long entered=classroom("CHECKED_IN",1);cancel(entered).andExpect(status().isConflict());assertThat(events(at)).isZero();assertThat(events(entered)).isZero();
    }
    @Test void classroomCannotCancelForAnotherAccountOrWithoutCsrf() throws Exception {
        long id=classroom("RESERVED",1);String path="/api/v1/reservations/"+id+"/cancel";
        mockMvc.perform(post(path).with(user("student02")).with(csrf())).andExpect(status().isNotFound());
        mockMvc.perform(post(path)).andExpect(status().isForbidden());assertThat(state(id)).isEqualTo("RESERVED");
    }
    @Test void classroomCancelledByNoShowOrDisableCannotChangeItsReason() throws Exception {
        long absent=classroom("RESERVED",-16);assertThat(venues.handle(absent)).isTrue();cancel(absent).andExpect(status().isConflict());
        long disabled=classroom("CANCELLED",1);jdbcTemplate.update("UPDATE reservation SET cancel_reason='RESOURCE_DISABLED' WHERE id=?",disabled);
        cancel(disabled).andExpect(status().isConflict());assertThat(violations()).isZero();
        assertThat(jdbcTemplate.queryForObject("SELECT cancel_reason FROM reservation WHERE id=?",String.class,disabled)).isEqualTo("RESOURCE_DISABLED");
    }
    @Test void classroomCancellationKeepsOtherBookingsAndTeachingBlocks() throws Exception {
        long id=classroom("RESERVED",1);long other=booking(2,401,"RESERVED",NOW.plusHours(2),NOW.plusHours(3));
        seedTeachingBlock(401,NOW.plusHours(3),NOW.plusHours(4));cancel(id).andExpect(status().isOk());
        assertThat(state(other)).isEqualTo("RESERVED");assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM resource_block WHERE resource_id=401",Integer.class)).isEqualTo(1);
    }
    @Test void teacherCanCancelTheirClassroomAndEventFailureRollsBack() throws Exception {
        long id=classroom("RESERVED",1);jdbcTemplate.update("UPDATE reservation SET user_id=3 WHERE id=?",id);
        doThrow(new IllegalStateException("audit unavailable")).when(history).insertEvent(eq(id),anyString(),any(),any(),anyString(),anyString());
        mockMvc.perform(post("/api/v1/reservations/"+id+"/cancel").with(user("teacher01")).with(csrf())).andExpect(status().isInternalServerError());
        assertThat(state(id)).isEqualTo("RESERVED");reset(history);
        mockMvc.perform(post("/api/v1/reservations/"+id+"/cancel").with(user("teacher01")).with(csrf())).andExpect(status().isOk());
    }
    @Test void releasedSeatAndClassroomCanActuallyBeRebooked() throws Exception {
        long seat=booking(1,101,"CHECKED_IN",NOW.plusMinutes(1),NOW.plusHours(1));card(seat,"check-out",101).andExpect(status().isOk());
        long room=classroom("RESERVED",1);cancel(room).andExpect(status().isOk());
        for (long resource : List.of(101L,401L)) {
            var payload = objectMapper.createObjectNode().put("resourceId", String.valueOf(resource))
                    .put("startTime", iso(resource==101 ? NOW.toLocalDate().atStartOfDay() : NOW.plusMinutes(1))).put("endTime", iso(resource==101 ? NOW.toLocalDate().plusDays(1).atStartOfDay() : NOW.plusHours(1)))
                    .put("clientRequestId", UUID.randomUUID().toString());
            if (resource == 401L) payload.put("applicationReason", "课程活动安排");
            var postBooking = post("/api/v1/reservations").with(user("student02")).with(csrf())
                    .contentType(MediaType.APPLICATION_JSON);
            if (resource == 401L) {
                mockMvc.perform(postBooking.content(payload.toString()))
                        .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("USER_RESERVATION_CONFLICT"));
                assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM reservation WHERE user_id=2", Integer.class)).isOne();
                postBooking.with(user("teacher01"));
                mockMvc.perform(postBooking.content(payload.toString())).andExpect(status().isCreated())
                        .andExpect(jsonPath("$.data.status").value("PENDING_APPROVAL"));
                mockMvc.perform(postBooking.content(payload.toString())).andExpect(status().isOk());
                continue;
            }
            mockMvc.perform(postBooking.content(payload.toString())).andExpect(status().isCreated());
            mockMvc.perform(postBooking.content(payload.toString())).andExpect(status().isOk());
        }
        mockMvc.perform(get("/api/v1/reservations/dashboard").with(user("student02")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.today.length()").value(1))
                .andExpect(jsonPath("$.data.recent[0].resourceId").value("101"));
        mockMvc.perform(get("/api/v1/reservations/dashboard")).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.completed").value(1)).andExpect(jsonPath("$.data.today.length()").value(0));
    }

    @Test void personalDashboardCountsOnlyOwnIncidents() throws Exception {
        long id = booking(1,101,"CANCELLED",NOW.minusHours(1),NOW);
        jdbcTemplate.update("INSERT INTO violation_record(reservation_id,user_id,violation_type,occurred_at) VALUES (?,1,'NO_SHOW',?)",id,NOW);
        mockMvc.perform(get("/api/v1/reservations/dashboard")).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.incidents[0].reason").value("NO_SHOW"));
        mockMvc.perform(get("/api/v1/reservations/dashboard").with(user("student02")))
                .andExpect(jsonPath("$.data.incidents.length()").value(0));
        mockMvc.perform(get("/api/v1/reservations/dashboard").with(user("admin01"))).andExpect(status().isForbidden());
    }
    @Test void concurrentPersonalBookingsPermitOnlyOne() throws Exception {
        var results = new java.util.concurrent.ConcurrentLinkedQueue<Integer>();
        java.util.function.LongConsumer create = resource -> {
            try {
                var payload = objectMapper.createObjectNode().put("resourceId", String.valueOf(resource))
                        .put("startTime", iso(resource==101 ? NOW.toLocalDate().atStartOfDay() : NOW.plusMinutes(1))).put("endTime", iso(resource==101 ? NOW.toLocalDate().plusDays(1).atStartOfDay() : NOW.plusHours(1)))
                        .put("clientRequestId", UUID.randomUUID().toString());
                var response = mockMvc.perform(post("/api/v1/reservations").with(user("student02")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(payload.toString())).andReturn().getResponse();
                if (response.getStatus() == 409) assertThat(response.getContentAsString()).contains("USER_RESERVATION_CONFLICT");
                results.add(response.getStatus());
            } catch (Exception e) { throw new AssertionError(e); }
        };
        race(() -> create.accept(101), () -> create.accept(401));
        assertThat(results).containsExactlyInAnyOrder(201,409);
    }


    @Test void pendingClassroomIsExclusiveAndRejectionIsVisibleToBothRoles() throws Exception {
        jdbcTemplate.update("UPDATE resource SET resource_type='CLASSROOM' WHERE id=401");
        var start = NOW.plusHours(1);
        var end = start.plusHours(1);
        var result = createBooking("student01", 401, start, end, "社团课程讨论").andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.status").value("PENDING_APPROVAL"))
                .andExpect(jsonPath("$.data.applicationReason").value("社团课程讨论"))
                .andReturn().getResponse().getContentAsByteArray();
        String id = objectMapper.readTree(result).at("/data/reservationId").asText();
        createBooking("student02", 401, start, end).andExpect(status().isConflict());
        mockMvc.perform(get("/api/v1/admin/reservations").with(user("admin01").roles("RESOURCE_ADMIN"))
                        .param("status", "PENDING_APPROVAL"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.items[0].reservationId").value(id))
                .andExpect(jsonPath("$.data.items[0].applicationReason").value("社团课程讨论"));
        review(id, "student01", "USER", "{\"approved\":true}").andExpect(status().isForbidden());
        review(id, "admin01", "RESOURCE_ADMIN", "{\"approved\":false}").andExpect(status().isBadRequest());
        review(id, "admin01", "RESOURCE_ADMIN", "{\"approved\":false,\"reason\":\"场地另有安排\"}")
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.cancelReason").value("APPROVAL_REJECTED"))
                .andExpect(jsonPath("$.data.reviewReason").value("场地另有安排"))
                .andExpect(jsonPath("$.data.applicationReason").value("社团课程讨论"));
        mockMvc.perform(get("/api/v1/reservations/" + id))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.reviewReason").value("场地另有安排"))
                .andExpect(jsonPath("$.data.applicationReason").value("社团课程讨论"));
        review(id, "admin01", "RESOURCE_ADMIN", "{\"approved\":true}").andExpect(status().isConflict());
        assertThat(violations()).isZero();
        createBooking("student02", 401, start, end).andExpect(status().isCreated());
    }

    @Test void classroomApplicationReasonIsTrimmedAndLimitedToOneHundredCodePoints() throws Exception {
        jdbcTemplate.update("UPDATE resource SET resource_type='CLASSROOM' WHERE id=401");
        var start = NOW.plusHours(1);
        var end = start.plusHours(1);

        createBookingWithoutApplicationReason("student01", 401, start, end)
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_ARGUMENT"));
        createBooking("student01", 401, start, end, "   ")
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_ARGUMENT"));
        createBooking("student01", 401, start, end, "课".repeat(101))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_ARGUMENT"));

        String hundredCodePoints = "😀".repeat(100);
        createBooking("student01", 401, start, end, "  " + hundredCodePoints + "  ")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.applicationReason").value(hundredCodePoints));
    }

    @Test void idempotentClassroomCreateRequiresTheSameNormalizedApplicationReason() throws Exception {
        jdbcTemplate.update("UPDATE resource SET resource_type='CLASSROOM' WHERE id=401");
        var start = NOW.plusHours(1);
        var end = start.plusHours(1);
        String key = UUID.randomUUID().toString();

        createBooking("student01", 401, start, end, key, "  社团会议  ")
                .andExpect(status().isCreated()).andExpect(jsonPath("$.data.applicationReason").value("社团会议"));
        createBooking("student01", 401, start, end, key, "社团会议")
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.applicationReason").value("社团会议"));
        createBooking("student01", 401, start, end, key, "课程讨论")
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("IDEMPOTENCY_CONFLICT"));
    }

    @Test void nonClassroomIgnoresApplicationReason() throws Exception {
        createBooking("student01", 401, NOW.plusHours(1), NOW.plusHours(2), "不适用于体育预约")
                .andExpect(status().isCreated()).andExpect(jsonPath("$.data.applicationReason").isEmpty());
    }

    @Test void classroomApprovesOrExpiresExactlyOnceAndOwnerMayCancelBeforeStart() throws Exception {
        String approved = Long.toString(classroom("PENDING_APPROVAL", 1));
        review(approved, "admin01", "RESOURCE_ADMIN", "{\"approved\":true}")
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.status").value("RESERVED"));
        assertThat(events(Long.parseLong(approved))).isEqualTo(1);

        long cancelled = classroom("PENDING_APPROVAL", 2);
        cancel(cancelled).andExpect(status().isOk());
        assertThat(state(cancelled)).isEqualTo("CANCELLED");

        long expired = classroom("PENDING_APPROVAL", 0);
        review(Long.toString(expired), "admin01", "RESOURCE_ADMIN", "{\"approved\":true}")
                .andExpect(status().isConflict());
        assertThat(venues.expireClassroomApproval(expired)).isTrue();
        assertThat(venues.expireClassroomApproval(expired)).isFalse();
        assertThat(jdbcTemplate.queryForObject("SELECT cancel_reason FROM reservation WHERE id=?", String.class, expired))
                .isEqualTo("APPROVAL_EXPIRED");
        assertThat(events(expired)).isEqualTo(1);
        assertThat(violations()).isZero();
    }

    @Test void oneActiveSeatAcrossTwoDatesButReleaseAllowsAnotherBooking() throws Exception {
        var today = NOW.toLocalDate().atStartOfDay();
        var result = createBooking("student01", 101, today, today.plusDays(1)).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsByteArray();
        String id = objectMapper.readTree(result).at("/data/reservationId").asText();
        createBooking("student01", 102, today.plusDays(1), today.plusDays(2))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("SEAT_ALREADY_BOOKED"));
        cancel(Long.parseLong(id)).andExpect(status().isOk());
        createBooking("student01", 102, today.plusDays(1), today.plusDays(2)).andExpect(status().isCreated());
    }

    @Test void concurrentRequestsForDifferentSeatsAndDatesPermitOnlyOne() throws Exception {
        var today = NOW.toLocalDate().atStartOfDay();
        var statuses = new ConcurrentLinkedQueue<Integer>();
        java.util.function.BiConsumer<Long, LocalDateTime> create = (seat, day) -> {
            try {
                var response = createBooking("student01", seat, day, day.plusDays(1)).andReturn().getResponse();
                if (response.getStatus() == 409) {
                    assertThat(objectMapper.readTree(response.getContentAsByteArray()).path("code").asText())
                            .isEqualTo("SEAT_ALREADY_BOOKED");
                }
                statuses.add(response.getStatus());
            } catch (Exception exception) {
                throw new AssertionError(exception);
            }
        };
        race(() -> create.accept(101L, today), () -> create.accept(102L, today.plusDays(1)));
        assertThat(statuses).containsExactlyInAnyOrder(201, 409);
    }

    @Test void sportsBufferAppearsInAvailabilityAndNinetyMinutesIsInclusive() throws Exception {
        var id = booking(2, 401, "COMPLETED", NOW.minusHours(1), NOW);
        jdbcTemplate.update("UPDATE reservation SET check_in_at=?, check_out_at=? WHERE id=?", NOW.minusHours(1), NOW.plusMinutes(5), id);
        mockMvc.perform(get("/api/v1/resources/401/availability").param("date", NOW.toLocalDate().toString()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.availablePeriods[0].startTime").value(iso(NOW.plusMinutes(10))));
        createBooking("student01", 401, NOW.plusMinutes(9), NOW.plusHours(1))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("RESERVATION_CONFLICT"));
        createBooking("student01", 401, NOW.plusMinutes(10), NOW.plusMinutes(101))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("SPORT_DURATION_LIMIT"));
        createBooking("student01", 401, NOW.plusMinutes(10), NOW.plusMinutes(100)).andExpect(status().isCreated());
        createBooking("student02", 401, NOW.plusMinutes(109), NOW.plusHours(3)).andExpect(status().isConflict());
        createBooking("student02", 401, NOW.plusMinutes(110), NOW.plusHours(3)).andExpect(status().isCreated());
    }

    @Test void mineListsActiveFirstAndUsesSubmissionTimeWithinBothGroups() throws Exception {
        long completed = booking(1, 401, "COMPLETED", NOW.minusHours(1), NOW);
        long pending = classroom("PENDING_APPROVAL", 15);
        long cancelled = booking(1, 101, "CANCELLED", NOW.plusHours(1), NOW.plusHours(2));
        long reserved = booking(1, 101, "RESERVED", NOW.plusHours(3), NOW.plusHours(4));
        jdbcTemplate.update("UPDATE reservation SET created_at=? WHERE id=?", NOW.minusMinutes(10), pending);
        jdbcTemplate.update("UPDATE reservation SET created_at=? WHERE id=?", NOW.minusMinutes(20), reserved);
        jdbcTemplate.update("UPDATE reservation SET created_at=? WHERE id=?", NOW.minusMinutes(5), completed);
        jdbcTemplate.update("UPDATE reservation SET created_at=? WHERE id=?", NOW.minusMinutes(15), cancelled);
        mockMvc.perform(get("/api/v1/reservations/mine").param("size", "2"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.items[0].reservationId").value(Long.toString(pending)))
                .andExpect(jsonPath("$.data.items[1].reservationId").value(Long.toString(reserved)));
        mockMvc.perform(get("/api/v1/reservations/mine").param("size", "2").param("page", "2"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.items[0].reservationId").value(Long.toString(completed)))
                .andExpect(jsonPath("$.data.items[1].reservationId").value(Long.toString(cancelled)));
    }

    private ResultActions review(String id, String account, String role, String body) throws Exception {
        return mockMvc.perform(post("/api/v1/admin/reservations/" + id + "/review").with(user(account).roles(role)).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private ResultActions createBooking(String account, long resource, LocalDateTime start, LocalDateTime end) throws Exception {
        String type = jdbcTemplate.queryForObject("SELECT resource_type FROM resource WHERE id=?", String.class, resource);
        String reason = "CLASSROOM".equals(type) ? "教室预约用途" : null;
        return createBooking(account, resource, start, end, UUID.randomUUID().toString(), reason,
                "CLASSROOM".equals(type));
    }

    private ResultActions createBooking(String account, long resource, LocalDateTime start, LocalDateTime end,
                                        String applicationReason) throws Exception {
        return createBooking(account, resource, start, end, UUID.randomUUID().toString(), applicationReason, true);
    }

    private ResultActions createBooking(String account, long resource, LocalDateTime start, LocalDateTime end,
                                        String requestId, String applicationReason) throws Exception {
        return createBooking(account, resource, start, end, requestId, applicationReason, true);
    }

    private ResultActions createBookingWithoutApplicationReason(String account, long resource,
                                                                LocalDateTime start, LocalDateTime end) throws Exception {
        return createBooking(account, resource, start, end, UUID.randomUUID().toString(), null, false);
    }

    private ResultActions createBooking(String account, long resource, LocalDateTime start, LocalDateTime end,
                                        String requestId, String applicationReason, boolean includeReason) throws Exception {
        var payload = objectMapper.createObjectNode().put("resourceId", Long.toString(resource))
                .put("startTime", iso(start)).put("endTime", iso(end)).put("clientRequestId", requestId);
        if (includeReason) payload.put("applicationReason", applicationReason);
        return mockMvc.perform(post("/api/v1/reservations").with(user(account)).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(payload.toString()));
    }

    @Test void temporaryLeaveKeepsSeatAndReturnEndsBreak() {
        long id=seat("CHECKED_IN");
        assertThat(cards.pause(1,id,101,"start").state()).isEqualTo("TEMP_LEAVE");
        assertThat(cards.pause(1,id,101,"exit").state()).isEqualTo("TEMP_EXIT");
        assertThat(cards.pause(1,id,101,"return").state()).isEqualTo("INSIDE");
        cards.expireSeat(new LifecycleMapper.Candidate(id,101));
        assertThat(state(id)).isEqualTo("CHECKED_IN");
        assertThat(violations()).isZero();
    }

    @Test void missingExitSwipeOnReturnReleasesOnce() {
        long id=seat("CHECKED_IN");
        cards.pause(1,id,101,"start");
        assertThat(cards.pause(1,id,101,"return").state()).isEqualTo("RELEASED");
        assertThat(violations()).isOne();
        assertThat(state(id)).isEqualTo("COMPLETED");
    }

    @Autowired LifecycleMapper library;
    @Test void temporaryLeaveExpiresAtSixtyMinutes() {
        long id=booking(1,101,"CHECKED_IN",NOW.minusHours(2),NOW.plusHours(1));
        cards.pause(1,id,101,"start");
        jdbcTemplate.update("UPDATE reservation_event SET occurred_at=? WHERE reservation_id=?",NOW.minusMinutes(60),id);
        var rows=library.endingSeats(NOW,NOW.minusMinutes(60),0);
        assertThat(rows).hasSize(1);
        cards.expireSeat(rows.getFirst());
        cards.expireSeat(rows.getFirst());
        assertThat(state(id)).isEqualTo("COMPLETED");
        assertThat(violations()).isOne();
    }

    private void race(Runnable first,Runnable second)throws Exception {
        var go=new CountDownLatch(1);
        try(var pool=Executors.newFixedThreadPool(2)) {
            var a=pool.submit(()->{go.await();first.run();return true;});var b=pool.submit(()->{go.await();second.run();return true;});
            go.countDown();a.get(10,TimeUnit.SECONDS);b.get(10,TimeUnit.SECONDS);
        }
    }
}
