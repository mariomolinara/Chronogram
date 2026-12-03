package it.unicas.chronogram.admin.dto;

import it.unicas.chronogram.domain.Activity;
import it.unicas.chronogram.domain.ActivityType;

import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * One activity in the researcher's data view. Pseudonymised like the CSV export:
 * the numeric {@code userId} is the only link to a person, never an email.
 * {@code costEuro} is a string, as everywhere else in the API.
 */
public record AdminActivityResponse(
        Integer activityId,
        Integer userId,
        LocalDate activityDate,
        LocalDateTime startTime,
        LocalDateTime endTime,
        Integer durationMins,
        Integer activityTypeId,
        String activityTypeName,
        String name,
        String details,
        String recurrence,
        Integer pleasantness,
        String location,
        String costEuro,
        LocalDateTime createdAt
) {

    public static AdminActivityResponse from(Activity a) {
        ActivityType type = a.getActivityType();
        return new AdminActivityResponse(
                a.getId(),
                a.getUserId(),
                a.getActivityDate(),
                a.getStartTime(),
                a.getEndTime(),
                a.getDurationMins(),
                type != null ? type.getId() : null,
                type != null ? type.getName() : null,
                a.getName(),
                a.getDetails(),
                a.getRecurrence(),
                a.getPleasantness(),
                a.getLocation(),
                a.getCostEuro() != null ? a.getCostEuro().toPlainString() : null,
                a.getCreatedAt());
    }
}
