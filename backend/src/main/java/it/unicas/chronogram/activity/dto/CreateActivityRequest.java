package it.unicas.chronogram.activity.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * Payload to create an activity. The owning user is taken from the JWT, never
 * from the request body.
 * <p>
 * {@code name}, {@code details} and {@code recurrence} are optional here even
 * though the form requires the first and the last: clients that predate these
 * fields must keep working.
 */
public record CreateActivityRequest(
        @NotNull(message = "Activity type ID is required") Integer activityTypeId,
        @Min(value = 0, message = "Duration must be non-negative") Integer durationMins,
        @Min(value = -3, message = "Pleasantness must be between -3 and 3")
        @Max(value = 3, message = "Pleasantness must be between -3 and 3") Integer pleasantness,
        String location,
        String costEuro,
        @Size(max = 150, message = "Name must be at most 150 characters") String name,
        @Size(max = 500, message = "Details must be at most 500 characters") String details,
        @Pattern(regexp = "^$|^[RrEe]$", message = "Recurrence must be R (routinary) or E (exceptional)")
        String recurrence
) {
}
