package org.campus.campussharebackend.job;

import java.time.Clock;
import org.campus.campussharebackend.common.TimeFormats;
import org.campus.campussharebackend.lifecycle.LifecycleMapper;
import org.campus.campussharebackend.service.CheckInService;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name="campusshare.seat-no-show.enabled",havingValue="true",matchIfMissing=true)
public class LibraryClosingJob {
    private final LifecycleMapper mapper;
    private final CheckInService cards;
    private final Clock clock;
    public LibraryClosingJob(LifecycleMapper mapper,CheckInService cards,@Qualifier("lifecycleClock") Clock clock) {
        this.mapper=mapper;
        this.cards=cards;
        this.clock=clock;
    }
    @Scheduled(fixedDelay=30000)
    public void scan() {
        var now=TimeFormats.now(clock);
        long after=0;
        while (true) {
            var rows=mapper.endingSeats(now,now.minusMinutes(60),after);
            for (var c:rows) {
                try { cards.expireSeat(c); }
                catch (RuntimeException e) {
                    org.slf4j.LoggerFactory.getLogger(getClass()).error("Seat closure failed {}",c.id(),e);
                }
                after=c.id();
            }
            if (rows.size()<100) return;
        }
    }
}
