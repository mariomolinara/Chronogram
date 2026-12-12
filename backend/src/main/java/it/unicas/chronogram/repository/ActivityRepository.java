package it.unicas.chronogram.repository;

import it.unicas.chronogram.domain.Activity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

/**
 * Activity persistence. Besides the derived queries it is a
 * {@link JpaSpecificationExecutor}: the researcher's filtered list, its summary
 * and the filtered CSV export all go through the same
 * {@link ActivitySpecifications#matching} so that they can never disagree.
 */
public interface ActivityRepository extends JpaRepository<Activity, Integer>,
        JpaSpecificationExecutor<Activity>, ActivityRepositoryCustom {

    List<Activity> findByUserIdAndActivityDateOrderByCreatedAtAsc(Integer userId, LocalDate activityDate);

    Optional<Activity> findByIdAndUserId(Integer id, Integer userId);

    /**
     * The activity the user LOGGED last (by moment of entry, not by when the
     * activity took place), or empty if they never logged any. Drives the
     * reminders: its {@code createdAt} says how long the diary has been silent,
     * its {@code timeZone} which clock the participant is living on.
     */
    Optional<Activity> findFirstByUserIdOrderByCreatedAtDescIdDesc(Integer userId);

    /**
     * Number of logged activities per calendar day since {@code from}, oldest
     * first - the temporal distribution shown on the admin dashboard. Days with
     * no activity are absent and are filled in by the caller.
     */
    @Query("""
            SELECT a.activityDate AS day, COUNT(a) AS total
            FROM Activity a
            WHERE a.activityDate >= :from
            GROUP BY a.activityDate
            ORDER BY a.activityDate
            """)
    List<DailyCount> countPerDaySince(@Param("from") LocalDate from);

    /**
     * The user's latest named activities, newest first, from which the
     * "recent activities" shortcuts are de-duplicated. Bounded so that a
     * long-time participant does not load their whole history.
     */
    List<Activity> findTop200ByUserIdAndNameIsNotNullOrderByCreatedAtDescIdDesc(Integer userId);

    /**
     * Every user who logged at least one activity, ascending id, with how much
     * they logged - the participant picker of the researcher's data view. Same
     * shape as {@link #summariseByUserIds(Collection)}, without the id filter.
     */
    @Query("""
            SELECT a.userId AS userId, COUNT(a) AS total, MAX(a.activityDate) AS lastDay
            FROM Activity a
            GROUP BY a.userId
            ORDER BY a.userId
            """)
    List<UserActivitySummary> summariseAllUsers();

    /**
     * How much each of the given users has logged, and when they last did.
     * Fetched in one query for the whole page of the user list rather than per
     * row, which would be a query per user.
     */
    @Query("""
            SELECT a.userId AS userId, COUNT(a) AS total, MAX(a.activityDate) AS lastDay
            FROM Activity a
            WHERE a.userId IN :userIds
            GROUP BY a.userId
            """)
    List<UserActivitySummary> summariseByUserIds(@Param("userIds") Collection<Integer> userIds);

    /** Projection for {@link #summariseByUserIds(Collection)}. */
    interface UserActivitySummary {
        Integer getUserId();

        long getTotal();

        LocalDate getLastDay();
    }
}
