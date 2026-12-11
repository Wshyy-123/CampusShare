package org.campus.campussharebackend.schedule;

/** Removes only the storage envelope of an imported course, never a manual note. */
public final class TeachingNotes {
    private static final String PREFIX = "教学占用｜";
    private static final String EMPTY = "教学占用（批量导入）";
    private TeachingNotes() {}

    public static String content(String reason, Long sourceBatchId) {
        String value = reason == null ? "" : reason;
        if (sourceBatchId == null) return value;
        if (value.equals(EMPTY)) return "";
        return value.startsWith(PREFIX) ? value.substring(PREFIX.length()) : value;
    }

    public static String stored(String note) {
        return note.isEmpty() ? EMPTY : PREFIX + note;
    }
}
