package it.unicas.chronogram.repository;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * Optional criteria on activities, as chosen by the researcher. Every component
 * may be null, meaning "no constraint"; {@link #none()} therefore matches every
 * activity. Ranges are inclusive. {@code from} / {@code to} apply to the
 * activity date; {@code q} is a case-insensitive "contains" on name or details.
 * <p>
 * Validation (from &lt;= to, etc.) belongs to the caller: this is a plain value.
 */
public record ActivityFilter(
        Integer userId,
        LocalDate from,
        LocalDate to,
        Integer activityTypeId,
        Integer pleasantnessMin,
        Integer pleasantnessMax,
        BigDecimal costMin,
        BigDecimal costMax,
        String q
) {

    public static ActivityFilter none() {
        return new ActivityFilter(null, null, null, null, null, null, null, null, null);
    }
}
