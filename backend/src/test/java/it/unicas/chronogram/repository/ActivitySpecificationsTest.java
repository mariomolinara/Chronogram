package it.unicas.chronogram.repository;

import it.unicas.chronogram.domain.Activity;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.Expression;
import jakarta.persistence.criteria.Path;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Unit test of the predicate builder against mocked Criteria objects: which
 * constraints a filter produces, and the LIKE escaping. That the generated SQL
 * runs on MySQL is covered by {@code RepositoryQueriesIntegrationTest}.
 */
@SuppressWarnings("unchecked")
class ActivitySpecificationsTest {

    private final Root<Activity> root = mock(Root.class, RETURNS_DEEP_STUBS);
    private final CriteriaQuery<?> query = mock(CriteriaQuery.class);
    private final CriteriaBuilder cb = mock(CriteriaBuilder.class);

    @Test
    void anEmptyFilterProducesNoPredicateAtAll() {
        Predicate predicate = ActivitySpecifications.matching(ActivityFilter.none()).toPredicate(root, query, cb);

        assertThat(predicate).isNull();
        verifyNoInteractions(cb);
    }

    @Test
    void aNullFilterBehavesLikeAnEmptyOne() {
        assertThat(ActivitySpecifications.matching(null).toPredicate(root, query, cb)).isNull();
    }

    @Test
    void everyFilterBecomesOneConjunct() {
        Predicate combined = mock(Predicate.class);
        when(cb.and(any(Predicate[].class))).thenReturn(combined);
        ActivityFilter filter = new ActivityFilter(42, LocalDate.of(2026, 8, 1), LocalDate.of(2026, 8, 31),
                8, -1, 3, new BigDecimal("1"), new BigDecimal("9"), "gym");

        Predicate predicate = ActivitySpecifications.matching(filter).toPredicate(root, query, cb);

        assertThat(predicate).isSameAs(combined);
        verify(cb, times(2)).equal(any(Expression.class), any(Object.class));             // userId, type
        verify(cb, times(3)).greaterThanOrEqualTo(any(Expression.class), any(Comparable.class)); // from, pMin, cMin
        verify(cb, times(3)).lessThanOrEqualTo(any(Expression.class), any(Comparable.class));    // to, pMax, cMax
        verify(cb, times(2)).like(any(), eq("%gym%"), eq('!'));                          // name, details
        verify(cb).or(any(), any());
    }

    @Test
    void aBlankSearchTermIsIgnored() {
        Predicate predicate = ActivitySpecifications.matching(
                new ActivityFilter(null, null, null, null, null, null, null, null, "   ")).toPredicate(root, query, cb);

        assertThat(predicate).isNull();
        verify(cb, never()).like(any(), anyString(), eq('!'));
    }

    @Test
    void containsPatternLowerCasesTrimsAndEscapesWildcards() {
        assertThat(ActivitySpecifications.containsPattern("  Gym ")).isEqualTo("%gym%");
        assertThat(ActivitySpecifications.containsPattern("50%")).isEqualTo("%50!%%");
        assertThat(ActivitySpecifications.containsPattern("a_b")).isEqualTo("%a!_b%");
        assertThat(ActivitySpecifications.containsPattern("wow!")).isEqualTo("%wow!!%");
        assertThat(ActivitySpecifications.containsPattern(" ")).isNull();
        assertThat(ActivitySpecifications.containsPattern(null)).isNull();
    }

    @Test
    void theTypeFilterGoesThroughTheAssociationId() {
        Path<Object> typeId = mock(Path.class);
        when(root.get("activityType").get("id")).thenReturn(typeId);

        ActivitySpecifications.matching(new ActivityFilter(null, null, null, 8, null, null, null, null, null))
                .toPredicate(root, query, cb);

        verify(cb).equal(typeId, 8);
    }
}
