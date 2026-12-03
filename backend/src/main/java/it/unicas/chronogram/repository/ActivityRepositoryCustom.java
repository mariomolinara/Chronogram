package it.unicas.chronogram.repository;

import it.unicas.chronogram.domain.Activity;
import org.springframework.data.jpa.domain.Specification;

import java.math.BigDecimal;

/**
 * Aggregates that Spring Data's {@code JpaSpecificationExecutor} cannot express
 * (it only counts). Implemented in {@link ActivityRepositoryCustomImpl}.
 */
public interface ActivityRepositoryCustom {

    /**
     * Totals over every activity matching {@code spec} - the whole filtered set,
     * not a page of it - computed by the database in a single aggregate query.
     */
    ActivityTotals summarise(Specification<Activity> spec);

    /**
     * Raw totals. Sums and the average are null when no row contributes to them
     * (SQL semantics); the caller decides how to present that.
     */
    record ActivityTotals(long activities,
                          long participants,
                          Long totalMinutes,
                          BigDecimal totalCostEuro,
                          Double averagePleasantness) {
    }
}
