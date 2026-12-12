package it.unicas.chronogram.common;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Server-stamped timestamps seen from the participant's zone.
 * <p>
 * Every value is built from an absolute instant through the JVM's own zone, so
 * the expectations hold whatever zone the machine running the tests is in.
 */
class TimeZonesTest {

    /** 8 December 2026, 17:57:19 UTC: 18:57 in Rome, 23:27 in India. */
    private static final Instant LOGGED_AT = Instant.parse("2026-12-08T17:57:19Z");

    private static LocalDateTime serverStamped(Instant instant) {
        return LocalDateTime.ofInstant(instant, ZoneId.systemDefault());
    }

    @Test
    void aServerTimestampBecomesTheSameAbsoluteInstant() {
        assertThat(TimeZones.toInstant(serverStamped(LOGGED_AT))).isEqualTo(LOGGED_AT);
        assertThat(TimeZones.toInstant(null)).isNull();
    }

    @Test
    void theInstantIsTruncatedToTheSecond() {
        LocalDateTime withNanos = serverStamped(LOGGED_AT).plusNanos(123_456_789);

        assertThat(TimeZones.toInstant(withNanos)).isEqualTo(LOGGED_AT);
    }

    @Test
    void aServerTimestampIsShownOnTheParticipantsClock() {
        LocalDateTime stamped = serverStamped(LOGGED_AT);

        // The case reported from the field: a participant in India.
        assertThat(TimeZones.inZone(stamped, "Asia/Kolkata"))
                .isEqualTo(LocalDateTime.of(2026, 12, 8, 23, 27, 19));
        assertThat(TimeZones.inZone(stamped, "Europe/Rome"))
                .isEqualTo(LocalDateTime.of(2026, 12, 8, 18, 57, 19));
        // Across the date line the day changes too.
        assertThat(TimeZones.inZone(stamped, "Pacific/Auckland"))
                .isEqualTo(LocalDateTime.of(2026, 12, 9, 6, 57, 19));
    }

    @Test
    void daylightSavingFollowsTheParticipantsZoneNotTheServers() {
        // 1 July, 10:00 UTC: Rome is on summer time (+2), India has none (+5:30).
        LocalDateTime stamped = serverStamped(Instant.parse("2026-07-01T10:00:00Z"));

        assertThat(TimeZones.inZone(stamped, "Europe/Rome")).isEqualTo(LocalDateTime.of(2026, 7, 1, 12, 0));
        assertThat(TimeZones.inZone(stamped, "Asia/Kolkata")).isEqualTo(LocalDateTime.of(2026, 7, 1, 15, 30));
    }

    @Test
    void anUnknownZoneGivesNoLocalTimeRatherThanAWrongOne() {
        LocalDateTime stamped = serverStamped(LOGGED_AT);

        assertThat(TimeZones.inZone(stamped, null)).isNull();
        assertThat(TimeZones.inZone(stamped, "Mars/Olympus")).isNull();
        assertThat(TimeZones.inZone(null, "Asia/Kolkata")).isNull();
    }

    @Test
    void zoneIdsAreTrimmedAndCheckedAgainstTheKnownZones() {
        assertThat(TimeZones.normalizeZoneId("  Asia/Kolkata ")).isEqualTo("Asia/Kolkata");
        assertThat(TimeZones.normalizeZoneId("UTC")).isEqualTo("UTC");
        // The legacy alias some devices still report is a real zone: kept as sent.
        assertThat(TimeZones.normalizeZoneId("Asia/Calcutta")).isEqualTo("Asia/Calcutta");

        assertThat(TimeZones.normalizeZoneId(null)).isNull();
        assertThat(TimeZones.normalizeZoneId("")).isNull();
        assertThat(TimeZones.normalizeZoneId("Mars/Olympus")).isNull();
        // Fixed offsets carry no daylight-saving rules and are not what a device reports.
        assertThat(TimeZones.normalizeZoneId("+05:30")).isNull();
        assertThat(TimeZones.normalizeZoneId("GMT+5")).isNull();
        assertThat(TimeZones.normalizeZoneId("A".repeat(TimeZones.MAX_ZONE_ID_LENGTH + 1))).isNull();
    }
}
