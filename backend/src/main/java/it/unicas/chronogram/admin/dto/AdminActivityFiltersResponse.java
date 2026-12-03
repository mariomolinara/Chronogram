package it.unicas.chronogram.admin.dto;

import java.util.List;

/**
 * The values the researcher's filters can take: the participants who logged
 * something (by pseudonymous id, ascending) and the activity categories.
 */
public record AdminActivityFiltersResponse(List<Participant> participants,
                                           List<ActivityTypeOption> activityTypes) {

    public record Participant(Integer userId, long activityCount) {
    }

    public record ActivityTypeOption(Integer activityTypeId, String name) {
    }
}
