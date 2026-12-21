package org.campus.campussharebackend.service;

import java.time.LocalDateTime;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

@Service
public class ReservationCreditService {
    private static final int WINDOW_DAYS = 30;
    private static final int MAX_SUSPENSION_DAYS = 7;
    private final JdbcTemplate db;

    public ReservationCreditService(JdbcTemplate db) {
        this.db = db;
    }

    public record Snapshot(int score, int completed, int violations, LocalDateTime suspendedUntil) {}
    private record Change(LocalDateTime time, int delta) {}

    public Snapshot snapshot(long owner, LocalDateTime now) {
        var recentLimit = now.minusDays(MAX_SUSPENSION_DAYS);
        var changes = db.query("""
                SELECT moment, delta FROM (
                  SELECT v.occurred_at AS moment, -5 AS delta FROM violation_record v
                  JOIN reservation b ON b.id=v.reservation_id AND b.user_id=v.user_id
                  LEFT JOIN credit_appeal a ON a.violation_id=v.id
                  WHERE v.user_id=? AND COALESCE(a.decision,'')!='APPROVED'
                  UNION ALL
                  SELECT MIN(e.occurred_at), 2 FROM reservation_event e JOIN reservation b ON b.id=e.reservation_id
                  WHERE b.user_id=? AND e.event_type='COMPLETED'
                  AND NOT EXISTS (SELECT 1 FROM violation_record v WHERE v.reservation_id=b.id)
                  GROUP BY b.id
                ) changes WHERE moment BETWEEN ? AND ? ORDER BY moment,delta
                """, (row, n) -> new Change(row.getTimestamp("moment").toLocalDateTime(), row.getInt("delta")),
                owner, owner, windowStart(recentLimit), now);
        var since = windowStart(now);
        int score = 100;
        int completed = 0;
        int violations = 0;
        LocalDateTime until = null;
        for (int i = 0; i < changes.size(); i++) {
            var change = changes.get(i);
            if (!change.time().isBefore(since)) {
                score = adjust(score, change.delta());
                if (change.delta() < 0) violations++;
                else completed++;
            }
            if (change.delta() >= 0 || !change.time().isAfter(recentLimit)) continue;

            // Evaluate the score on the violation date so a rolling-window change
            // or a later successful check-out cannot shorten an existing suspension.
            int eventScore = scoreThrough(changes, i, windowStart(change.time()));
            int days = eventScore < 75 ? 7 : eventScore < 85 ? 3 : 0;
            var end = change.time().plusDays(days);
            if (now.isBefore(end) && (until == null || until.isBefore(end))) until = end;
        }
        return new Snapshot(score, completed, violations, until);
    }

    private static LocalDateTime windowStart(LocalDateTime value) {
        return value.toLocalDate().minusDays(WINDOW_DAYS - 1).atStartOfDay();
    }

    private static int scoreThrough(List<Change> changes, int index, LocalDateTime since) {
        int score = 100;
        for (int i = 0; i <= index; i++) {
            var change = changes.get(i);
            if (!change.time().isBefore(since)) score = adjust(score, change.delta());
        }
        return score;
    }

    private static int adjust(int score, int delta) {
        return Math.max(0, Math.min(100, score + delta));
    }
}
