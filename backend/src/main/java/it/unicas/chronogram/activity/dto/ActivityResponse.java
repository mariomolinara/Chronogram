package it.unicas.chronogram.activity.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import it.unicas.chronogram.domain.Activity;
import it.unicas.chronogram.domain.ActivityType;

import it.unicas.chronogram.common.TimeZones;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * Activity representation returned to clients. Field names mirror the legacy
 * {@code ActivityDTO} (including the joined activity-type fields) so the
 * front-end keeps working unchanged. {@code costEuro} is a string as before.
 * <p>
 * {@code createdAt} is the server's wall-clock time with no offset, kept for
 * older clients. {@code createdAtUtc} is the same moment as an absolute instant
 * ({@code "2026-12-08T17:57:19Z"}): it is what a client must use to show
 * "logged at" in the participant's own time. {@code timeZone} is the device
 * zone recorded when the activity was logged, null for older rows.
 */
public record ActivityResponse(
        Integer activityId,
        LocalDate activityDate,
        Integer durationMins,
        Integer pleasantness,
        String location,
        String costEuro,
        Integer userId,
        Integer activityTypeId,
        LocalDateTime createdAt,
        LocalDateTime updatedAt,
        String activityTypeName,
        String activityTypeDescription,
        @JsonProperty("isInstrumental") Boolean isInstrumental,
        @JsonProperty("isRoutinary") Boolean isRoutinary,
        String name,
        String details,
        String recurrence,
        LocalDateTime startTime,
        LocalDateTime endTime,
        String timeZone,
        String createdAtUtc
) {

    public static ActivityResponse from(Activity a) {
        ActivityType type = a.getActivityType();
        return new ActivityResponse(
                a.getId(),
                a.getActivityDate(),
                a.getDurationMins(),
                a.getPleasantness(),
                a.getLocation(),
                a.getCostEuro() != null ? a.getCostEuro().toPlainString() : null,
                a.getUserId(),
                type != null ? type.getId() : null,
                a.getCreatedAt(),
                a.getUpdatedAt(),
                type != null ? type.getName() : null,
                type != null ? type.getDescription() : null,
                type != null ? type.getInstrumental() : null,
                type != null ? type.getRoutinary() : null,
                a.getName(),
                a.getDetails(),
                a.getRecurrence(),
                a.getStartTime(),
                a.getEndTime(),
                a.getTimeZone(),
                instantText(a.getCreatedAt())
        );
    }

    /** ISO-8601 instant as text, so the wire format does not depend on Jackson settings. */
    private static String instantText(LocalDateTime serverStamped) {
        Instant instant = TimeZones.toInstant(serverStamped);
        return instant != null ? instant.toString() : null;
    }
}
