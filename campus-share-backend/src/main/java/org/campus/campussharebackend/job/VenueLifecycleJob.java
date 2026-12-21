package org.campus.campussharebackend.job;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.function.LongConsumer;
import org.campus.campussharebackend.entity.Reservation;
import org.campus.campussharebackend.common.TimeFormats;
import org.campus.campussharebackend.config.SportsProperties;
import org.campus.campussharebackend.mapper.ReservationMapper;
import org.campus.campussharebackend.service.SportsNoShowService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name = "campusshare.venue-lifecycle.enabled", havingValue = "true", matchIfMissing = true)
public class VenueLifecycleJob {
    private static final Logger LOG = LoggerFactory.getLogger(VenueLifecycleJob.class);
    private final ReservationMapper mapper;
    private final SportsNoShowService service;
    private final Clock clock;
    private final SportsProperties sportsProperties;

    public VenueLifecycleJob(ReservationMapper mapper, SportsNoShowService service,
                             @Qualifier("lifecycleClock") Clock clock, SportsProperties sportsProperties) {
        this.mapper = mapper;
        this.service = service;
        this.clock = clock;
        this.sportsProperties = sportsProperties;
    }

    @Scheduled(fixedDelayString = "${campusshare.venue-lifecycle.scan-delay-ms:10000}", initialDelay = 0)
    public void scan() {
        var now = TimeFormats.now(clock);
        scanKind(now, mapper::findExpiredClassroomApprovals, service::expireClassroomApproval);
        scanKind(now, mapper::findVenueEnds, service::complete);
        scanKind(now.minusMinutes(sportsProperties.getCheckInGraceMinutes()), mapper::findVenueNoShows, service::handle);
    }

    @FunctionalInterface
    private interface Candidates {
        List<Reservation> read(LocalDateTime time, long after, int limit);
    }

    private void scanKind(LocalDateTime time, Candidates candidates, LongConsumer act) {
        long after = 0;
        while (true) {
            var rows = candidates.read(time, after, 100);
            if (rows.isEmpty()) return;
            for (var row : rows) {
                try {
                    act.accept(row.getId());
                } catch (RuntimeException ex) {
                    LOG.error("Venue lifecycle failed: reservation={}; retry next scan", row.getId(), ex);
                }
                after = row.getId();
            }
        }
    }
}
