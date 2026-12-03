package it.unicas.chronogram.activity.dto;

import it.unicas.chronogram.domain.Activity;
import it.unicas.chronogram.domain.ActivityType;

/**
 * A template for re-logging an activity the participant has logged before.
 * <p>
 * Pleasantness and start / end time are deliberately absent: they describe one
 * occurrence and must be entered fresh every time, otherwise a participant
 * re-logging "Breakfast" would silently carry over yesterday's mood.
 * {@code costEuro} is a string, as in {@link ActivityResponse}.
 */
public record RecentActivityResponse(
        String name,
        String details,
        Integer activityTypeId,
        String activityTypeName,
        String recurrence,
        String location,
        Integer durationMins,
        String costEuro
) {

    public static RecentActivityResponse from(Activity a) {
        ActivityType type = a.getActivityType();
        return new RecentActivityResponse(
                a.getName(),
                a.getDetails(),
                type != null ? type.getId() : null,
                type != null ? type.getName() : null,
                a.getRecurrence(),
                a.getLocation(),
                a.getDurationMins(),
                a.getCostEuro() != null ? a.getCostEuro().toPlainString() : null);
    }
}
