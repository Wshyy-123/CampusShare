package org.campus.campussharebackend.lifecycle;

import java.time.LocalDateTime;

/** Shared with the attendance owner. Exactly at the deadline, arrival is too late. */
public final class SeatArrivalDeadline {
    private SeatArrivalDeadline() {}

    public static LocalDateTime deadline(LocalDateTime accepted, LocalDateTime start) {
        var eight = start.toLocalDate().atTime(8, 0);
        if (start.toLocalDate().isAfter(accepted.toLocalDate())) return eight;
        var grace = accepted.plusMinutes(30);
        return grace.isAfter(eight) ? grace : eight;
    }

    public static boolean expired(LocalDateTime accepted, LocalDateTime start, LocalDateTime end, LocalDateTime now) {
        return !now.isBefore(end) || !now.isBefore(deadline(accepted, start));
    }
}
