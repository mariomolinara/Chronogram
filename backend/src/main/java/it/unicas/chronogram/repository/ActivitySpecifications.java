package it.unicas.chronogram.repository;

import it.unicas.chronogram.domain.Activity;
import jakarta.persistence.criteria.Predicate;
import org.springframework.data.jpa.domain.Specification;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * The single translation of an {@link ActivityFilter} into a JPA predicate,
 * shared by the researcher's list, its summary and the CSV export.
 * <p>
 * Kept to plain comparisons on mapped attributes - no functions beyond
 * {@code lower()} and {@code like}, no fetch joins - so that the same predicate
 * works unchanged inside a paged select, its count query and an aggregate query.
 */
public final class ActivitySpecifications {

    /**
     * Escape character for LIKE. Not the backslash: inside a MySQL string
     * literal {@code '\'} is an escape sequence, not a one-character string.
     */
    static final char LIKE_ESCAPE = '!';

    private ActivitySpecifications() {
    }

    public static Specification<Activity> matching(ActivityFilter filter) {
        ActivityFilter f = filter == null ? ActivityFilter.none() : filter;
        return (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();

            if (f.userId() != null) {
                predicates.add(cb.equal(root.get("userId"), f.userId()));
            }
            if (f.from() != null) {
                predicates.add(cb.greaterThanOrEqualTo(root.<LocalDate>get("activityDate"), f.from()));
            }
            if (f.to() != null) {
                predicates.add(cb.lessThanOrEqualTo(root.<LocalDate>get("activityDate"), f.to()));
            }
            if (f.activityTypeId() != null) {
                predicates.add(cb.equal(root.get("activityType").get("id"), f.activityTypeId()));
            }
            if (f.pleasantnessMin() != null) {
                predicates.add(cb.greaterThanOrEqualTo(root.<Integer>get("pleasantness"), f.pleasantnessMin()));
            }
            if (f.pleasantnessMax() != null) {
                predicates.add(cb.lessThanOrEqualTo(root.<Integer>get("pleasantness"), f.pleasantnessMax()));
            }
            if (f.costMin() != null) {
                predicates.add(cb.greaterThanOrEqualTo(root.<BigDecimal>get("costEuro"), f.costMin()));
            }
            if (f.costMax() != null) {
                predicates.add(cb.lessThanOrEqualTo(root.<BigDecimal>get("costEuro"), f.costMax()));
            }
            String pattern = containsPattern(f.q());
            if (pattern != null) {
                predicates.add(cb.or(
                        cb.like(cb.lower(root.get("name")), pattern, LIKE_ESCAPE),
                        cb.like(cb.lower(root.get("details")), pattern, LIKE_ESCAPE)));
            }

            // Null (not an empty conjunction) means "no WHERE clause" to Spring Data.
            return predicates.isEmpty() ? null : cb.and(predicates.toArray(new Predicate[0]));
        };
    }

    /**
     * {@code %term%}, lower-cased, with the LIKE wildcards in the user's text
     * escaped so that "50%" searches for a literal percent sign.
     */
    static String containsPattern(String q) {
        if (q == null || q.isBlank()) {
            return null;
        }
        String term = q.trim().toLowerCase(Locale.ROOT);
        StringBuilder escaped = new StringBuilder(term.length() + 2).append('%');
        for (char c : term.toCharArray()) {
            if (c == LIKE_ESCAPE || c == '%' || c == '_') {
                escaped.append(LIKE_ESCAPE);
            }
            escaped.append(c);
        }
        return escaped.append('%').toString();
    }
}
