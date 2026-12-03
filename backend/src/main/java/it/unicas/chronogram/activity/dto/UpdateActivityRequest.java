package it.unicas.chronogram.activity.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.time.LocalDateTime;

/**
 * Payload to update an activity. Only non-null fields are applied (partial update).
 * <p>
 * {@code formVersion} identifies the client's edit form. Clients built before the
 * name and recurrence were persisted (every Android build up to December 2026,
 * and browser tabs still running the old bundle) do not send it - and their edit
 * form pre-fills "name" with the CATEGORY name and "recurrence" with the
 * category's flag, because they never received the real values. Now that both are
 * stored, taking those two fields from such a client would silently overwrite
 * what the participant originally typed. So {@code name} and {@code recurrence}
 * are applied only when {@code formVersion} is present ({@link #CURRENT_FORM_VERSION}).
 */
public record UpdateActivityRequest(
        @NotNull(message = "Activity ID is required for update") Integer activityId,
        Integer activityTypeId,
        @Min(value = 0, message = "Duration must be non-negative") Integer durationMins,
        @Min(value = -3, message = "Pleasantness must be between -3 and 3")
        @Max(value = 3, message = "Pleasantness must be between -3 and 3") Integer pleasantness,
        String location,
        String costEuro,
        @Size(max = 150, message = "Name must be at most 150 characters") String name,
        @Size(max = 500, message = "Details must be at most 500 characters") String details,
        @Pattern(regexp = "^$|^[RrEe]$", message = "Recurrence must be R (routinary) or E (exceptional)")
        String recurrence,
        LocalDateTime startTime,
        LocalDateTime endTime,
        Integer formVersion
) {
    /** First form version whose edit screen shows the stored name and recurrence. */
    public static final int CURRENT_FORM_VERSION = 2;

    /** True when name / recurrence come from a form that displayed the real values. */
    public boolean sendsTrustworthyNameAndRecurrence() {
        return formVersion != null && formVersion >= CURRENT_FORM_VERSION;
    }
}
