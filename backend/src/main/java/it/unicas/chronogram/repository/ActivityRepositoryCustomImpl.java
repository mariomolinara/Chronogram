package it.unicas.chronogram.repository;

import it.unicas.chronogram.domain.Activity;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import jakarta.persistence.Tuple;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import org.springframework.data.jpa.domain.Specification;

import java.math.BigDecimal;

/**
 * Criteria-API implementation of {@link ActivityRepositoryCustom}. The WHERE
 * clause is produced by the very same {@link Specification} used for the paged
 * list, so the summary always describes exactly the rows the list pages through.
 * <p>
 * Result columns are read as {@link Number} rather than cast to a fixed type:
 * Hibernate 6 returns {@code SUM(int)} as Long and {@code AVG} as Double, and
 * reading them generically keeps this code independent of those details.
 * <p>
 * {@code @PersistenceContext} field injection instead of a constructor: it is the
 * documented, transaction-aware way to obtain the shared EntityManager inside a
 * Spring Data repository fragment.
 */
public class ActivityRepositoryCustomImpl implements ActivityRepositoryCustom {

    @PersistenceContext
    private EntityManager entityManager;

    @Override
    public ActivityTotals summarise(Specification<Activity> spec) {
        CriteriaBuilder cb = entityManager.getCriteriaBuilder();
        CriteriaQuery<Tuple> query = cb.createTupleQuery();
        Root<Activity> root = query.from(Activity.class);

        query.multiselect(
                cb.count(root),
                cb.countDistinct(root.get("userId")),
                cb.sum(root.<Integer>get("durationMins")),
                cb.sum(root.<BigDecimal>get("costEuro")),
                cb.avg(root.<Integer>get("pleasantness")));

        Predicate where = spec == null ? null : spec.toPredicate(root, query, cb);
        if (where != null) {
            query.where(where);
        }

        Tuple row = entityManager.createQuery(query).getSingleResult();
        return new ActivityTotals(
                longOrZero(row.get(0)),
                longOrZero(row.get(1)),
                row.get(2) == null ? null : ((Number) row.get(2)).longValue(),
                toBigDecimal(row.get(3)),
                row.get(4) == null ? null : ((Number) row.get(4)).doubleValue());
    }

    private static long longOrZero(Object value) {
        return value == null ? 0L : ((Number) value).longValue();
    }

    private static BigDecimal toBigDecimal(Object value) {
        if (value == null) {
            return null;
        }
        return value instanceof BigDecimal decimal ? decimal : new BigDecimal(value.toString());
    }
}
