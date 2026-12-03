package it.unicas.chronogram.admin.dto;

import java.util.List;

/**
 * A page of the researcher's activity view plus a summary of the whole filtered
 * set. The summary travels with the page because computing it from the visible
 * rows would be wrong as soon as there is more than one page.
 *
 * @param items      the activities on this page
 * @param page       zero-based page index actually applied
 * @param size       page size actually applied
 * @param totalItems activities matching the filter
 * @param totalPages number of pages for the filter
 * @param summary    totals over every matching activity, not just this page
 */
public record AdminActivityPageResponse(List<AdminActivityResponse> items,
                                        int page,
                                        int size,
                                        long totalItems,
                                        int totalPages,
                                        Summary summary) {

    /**
     * @param totalActivities     matching activities
     * @param participants        distinct users among them
     * @param totalMinutes        sum of their durations (0 when none)
     * @param totalCostEuro       sum of their costs, as a string ("0.00" when none)
     * @param averagePleasantness mean pleasantness, or null when no matching
     *                            activity has one
     */
    public record Summary(long totalActivities,
                          long participants,
                          long totalMinutes,
                          String totalCostEuro,
                          Double averagePleasantness) {
    }
}
