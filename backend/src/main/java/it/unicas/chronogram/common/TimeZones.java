package it.unicas.chronogram.common;

import java.time.DateTimeException;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;

/**
 * Time-zone helpers for timestamps the server stamps itself.
 * <p>
 * {@code created_at} / {@code updated_at} are written with
 * {@link LocalDateTime#now()}, i.e. as the wall-clock time of the server's own
 * zone, with no offset stored. That is unambiguous only as long as it is read
 * back with the same zone: a participant abroad who sees the raw value reads a
 * time that is hours away from their own. These helpers turn a server-stamped
 * value into an absolute instant, and from there into the participant's local
 * time when their zone is known.
 * <p>
 * Not for {@code start_time} / {@code end_time}: those are typed by the
 * participant and are already their local wall-clock time.
 */
public final class TimeZones {

    /** Longest zone id accepted; matches the {@code activity.time_zone} column. */
    public static final int MAX_ZONE_ID_LENGTH = 64;

    private TimeZones() {
    }

    /**
     * Zone the server stamps timestamps in. Read on every call rather than
     * cached, so it always matches what {@link LocalDateTime#now()} just used.
     */
    public static ZoneId server() {
        return ZoneId.systemDefault();
    }

    /**
     * A client-supplied IANA zone id ({@code "Asia/Kolkata"}), or null when it
     * is missing or not a zone this JVM knows.
     * <p>
     * Lenient on purpose: the zone is descriptive metadata, and refusing to
     * store an activity because a device reported an odd zone would lose the
     * data that matters. Fixed offsets ({@code "+05:30"}) are rejected: they
     * are not what a browser reports and they carry no daylight-saving rules.
     */
    public static String normalizeZoneId(String raw) {
        if (raw == null) {
            return null;
        }
        String candidate = raw.trim();
        if (candidate.isEmpty() || candidate.length() > MAX_ZONE_ID_LENGTH) {
            return null;
        }
        if (!"UTC".equals(candidate) && !ZoneId.getAvailableZoneIds().contains(candidate)) {
            return null;
        }
        try {
            return ZoneId.of(candidate).getId();
        } catch (DateTimeException e) {
            return null;
        }
    }

    /** The absolute instant of a server-stamped value, to the second; null-safe. */
    public static Instant toInstant(LocalDateTime serverStamped) {
        if (serverStamped == null) {
            return null;
        }
        return serverStamped.atZone(server()).toInstant().truncatedTo(ChronoUnit.SECONDS);
    }

    /**
     * A server-stamped value as the wall-clock time of {@code zoneId}, to the
     * second. Null when either argument is missing or the zone is not valid:
     * an unknown zone must give an empty cell, never a silently wrong time.
     */
    public static LocalDateTime inZone(LocalDateTime serverStamped, String zoneId) {
        String zone = normalizeZoneId(zoneId);
        if (serverStamped == null || zone == null) {
            return null;
        }
        return LocalDateTime.ofInstant(toInstant(serverStamped), ZoneId.of(zone));
    }
}
