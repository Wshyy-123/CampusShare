package org.campus.campussharebackend.reservation.service;

import java.time.LocalDateTime;
import java.util.concurrent.ConcurrentHashMap;

// Simulated entrance reader. A restart or a new campus day clears presence.
public final class LibraryGate {
    private LibraryGate() {}
    private static final ConcurrentHashMap<Long, LocalDateTime> entries = new ConcurrentHashMap<>();
    public static boolean inside(long id, LocalDateTime now) {
        var entry = entries.get(id);
        return entry != null && !entry.isAfter(now) && entry.toLocalDate().equals(now.toLocalDate());
    }
    public static void set(long id, LocalDateTime now, boolean present) {
        if (present) entries.put(id, now);
        else entries.remove(id);
    }
}
