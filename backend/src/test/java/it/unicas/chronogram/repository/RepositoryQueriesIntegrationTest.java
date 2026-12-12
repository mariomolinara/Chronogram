package it.unicas.chronogram.repository;

import it.unicas.chronogram.admin.AdminService;
import it.unicas.chronogram.admin.dto.AdminActivityPageResponse;
import it.unicas.chronogram.admin.dto.AdminActivityResponse;
import it.unicas.chronogram.domain.AccountStatus;
import it.unicas.chronogram.domain.Activity;
import it.unicas.chronogram.domain.ActivityType;
import it.unicas.chronogram.domain.PasswordResetToken;
import it.unicas.chronogram.domain.Role;
import it.unicas.chronogram.domain.UserAuth;
import it.unicas.chronogram.domain.UserProfile;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.annotation.Transactional;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Exercises the Spring Data derived/@Query methods against a real MySQL started
 * by Testcontainers, with Flyway migrations applied and Hibernate
 * {@code ddl-auto=validate} - the same setup as production, unlike an H2
 * {@code @DataJpaTest} which cannot validate the MySQL-specific schema.
 *
 * <p>Skipped automatically (not failed) when no Docker daemon is reachable, via
 * the same {@code @EnabledIf("dockerAvailable")} guard as
 * {@code AuthFlowIntegrationTest}, so the build stays green without Docker.
 */
@SpringBootTest
@Testcontainers
@EnabledIf("dockerAvailable")
@Transactional
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class RepositoryQueriesIntegrationTest {

    @Container
    static final MySQLContainer<?> MYSQL = new MySQLContainer<>("mysql:8.0")
            .withDatabaseName("chronogram");

    static boolean dockerAvailable() {
        try {
            return org.testcontainers.DockerClientFactory.instance().isDockerAvailable();
        } catch (Throwable t) {
            return false;
        }
    }

    @DynamicPropertySource
    static void datasourceProps(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", MYSQL::getJdbcUrl);
        registry.add("spring.datasource.username", MYSQL::getUsername);
        registry.add("spring.datasource.password", MYSQL::getPassword);
        registry.add("chronogram.security.jwt.secret",
                () -> "integration-test-secret-key-that-is-long-enough-32b");
    }

    // Mail is not exercised; avoid needing a real SMTP server for context startup.
    @MockBean private JavaMailSender mailSender;

    @Autowired private UserAuthRepository userAuthRepository;
    @Autowired private UserProfileRepository userProfileRepository;
    @Autowired private ActivityRepository activityRepository;
    @Autowired private ActivityTypeRepository activityTypeRepository;
    @Autowired private PasswordResetTokenRepository tokenRepository;
    @Autowired private AdminService adminService;
    @PersistenceContext private EntityManager entityManager;

    private UserAuth persistUser(String email) {
        UserAuth user = new UserAuth();
        user.setEmail(email);
        user.setPasswordHash("hash");
        user.setStatus(AccountStatus.ACTIVE);
        return userAuthRepository.saveAndFlush(user);
    }

    private Activity persistActivity(Integer userId, ActivityType type, LocalDate date, LocalDateTime createdAt) {
        Activity a = new Activity();
        a.setUserId(userId);
        a.setActivityType(type);
        a.setActivityDate(date);
        a.setDurationMins(30);
        a.setPleasantness(2);
        a.setLocation("Home");
        a.setCostEuro(new BigDecimal("1.00"));
        a.setCreatedAt(createdAt);
        return activityRepository.saveAndFlush(a);
    }

    // ---- UserAuthRepository ----

    @Test
    void findByEmailIgnoreCaseIsCaseInsensitive() {
        persistUser("Ada@Example.com");

        Optional<UserAuth> found = userAuthRepository.findByEmailIgnoreCase("ada@example.COM");

        assertThat(found).isPresent();
        assertThat(found.get().getEmail()).isEqualTo("Ada@Example.com");
    }

    @Test
    void existsByEmailIgnoreCaseMatchesRegardlessOfCase() {
        persistUser("Grace@Example.com");

        assertThat(userAuthRepository.existsByEmailIgnoreCase("grace@example.com")).isTrue();
        assertThat(userAuthRepository.existsByEmailIgnoreCase("unknown@example.com")).isFalse();
    }

    /**
     * The back-office search is the only query joining two entities that have no
     * JPA association, and it takes nullable enum/String parameters that behave
     * differently on a real MySQL than on an in-memory database - so it is
     * verified here rather than trusted.
     */
    @Test
    void searchFiltersByStatusAndFreeTextAndExcludesAdministrators() {
        UserAuth pending = persistUser("pending@example.com");
        pending.setStatus(AccountStatus.PENDING);
        userAuthRepository.saveAndFlush(pending);

        persistUser("active@example.com");

        UserAuth admin = persistUser("boss@example.com");
        admin.setRole(Role.ADMIN);
        userAuthRepository.saveAndFlush(admin);

        UserProfile profile = new UserProfile();
        profile.setUserId(pending.getUserId());
        profile.setName("Ada");
        profile.setSurname("Lovelace");
        userProfileRepository.saveAndFlush(profile);

        Pageable firstPage = PageRequest.of(0, 25, Sort.by(Sort.Direction.DESC, "userId"));

        // No filters at all: every participant, never an administrator.
        Page<UserAuth> all = userAuthRepository.search(Role.ADMIN, null, null, firstPage);
        assertThat(all.getContent()).extracting(UserAuth::getEmail)
                .contains("pending@example.com", "active@example.com")
                .doesNotContain("boss@example.com");

        // By state.
        Page<UserAuth> pendingOnly =
                userAuthRepository.search(Role.ADMIN, AccountStatus.PENDING, null, firstPage);
        assertThat(pendingOnly.getContent()).extracting(UserAuth::getEmail)
                .containsExactly("pending@example.com");

        // By a term that only the joined profile can satisfy.
        Page<UserAuth> byName = userAuthRepository.search(Role.ADMIN, null, "%lovelace%", firstPage);
        assertThat(byName.getContent()).extracting(UserAuth::getEmail)
                .containsExactly("pending@example.com");

        // By a term that only the email can satisfy.
        Page<UserAuth> byEmail = userAuthRepository.search(Role.ADMIN, null, "%active@%", firstPage);
        assertThat(byEmail.getContent()).extracting(UserAuth::getEmail)
                .containsExactly("active@example.com");
    }

    @Test
    void countByAccountStatusIgnoresAdministrators() {
        UserAuth blocked = persistUser("blocked@example.com");
        blocked.setStatus(AccountStatus.BLOCKED);
        userAuthRepository.saveAndFlush(blocked);

        UserAuth admin = persistUser("admin@example.com");
        admin.setRole(Role.ADMIN);
        admin.setStatus(AccountStatus.BLOCKED);
        userAuthRepository.saveAndFlush(admin);

        assertThat(userAuthRepository.countByAccountStatusAndRoleNot(AccountStatus.BLOCKED, Role.ADMIN))
                .isEqualTo(1);
    }

    /** The V4 migration must leave existing rows usable, not silently pending. */
    @Test
    void anAccountDefaultsToActiveSoTheMigrationCannotLockAnyoneOut() {
        UserAuth user = new UserAuth();
        user.setEmail("legacy@example.com");
        user.setPasswordHash("hash");
        UserAuth saved = userAuthRepository.saveAndFlush(user);

        assertThat(saved.getAccountStatus()).isEqualTo(AccountStatus.ACTIVE);
        assertThat(saved.isActive()).isTrue();
    }

    // ---- ActivityTypeRepository (seeded by Flyway V2) ----

    @Test
    void findAllByOrderByNameAscReturnsSeededTypesSortedByName() {
        List<ActivityType> types = activityTypeRepository.findAllByOrderByNameAsc();

        assertThat(types).isNotEmpty();
        List<String> names = types.stream().map(ActivityType::getName).toList();
        assertThat(names).isSorted();
    }

    // ---- ActivityRepository ----

    @Test
    void findByUserIdAndActivityDateOrdersByCreatedAtAscAndScopesToUserAndDate() {
        ActivityType type = activityTypeRepository.findAllByOrderByNameAsc().get(0);
        UserAuth owner = persistUser("owner@example.com");
        UserAuth other = persistUser("other@example.com");
        LocalDate today = LocalDate.of(2026, 7, 31);

        Activity later = persistActivity(owner.getUserId(), type, today, LocalDateTime.of(2026, 7, 31, 10, 0));
        Activity earlier = persistActivity(owner.getUserId(), type, today, LocalDateTime.of(2026, 7, 31, 8, 0));
        // Noise that must be excluded: different day and different user.
        persistActivity(owner.getUserId(), type, today.minusDays(1), LocalDateTime.of(2026, 7, 30, 9, 0));
        persistActivity(other.getUserId(), type, today, LocalDateTime.of(2026, 7, 31, 9, 0));

        List<Activity> result = activityRepository
                .findByUserIdAndActivityDateOrderByCreatedAtAsc(owner.getUserId(), today);

        assertThat(result).extracting(Activity::getId)
                .containsExactly(earlier.getId(), later.getId());
    }

    @Test
    void findByIdAndUserIdEnforcesOwnership() {
        ActivityType type = activityTypeRepository.findAllByOrderByNameAsc().get(0);
        UserAuth owner = persistUser("act-owner@example.com");
        UserAuth intruder = persistUser("intruder@example.com");
        Activity activity = persistActivity(
                owner.getUserId(), type, LocalDate.of(2026, 7, 31), LocalDateTime.now());

        assertThat(activityRepository.findByIdAndUserId(activity.getId(), owner.getUserId())).isPresent();
        // Same id, wrong owner -> not returned.
        assertThat(activityRepository.findByIdAndUserId(activity.getId(), intruder.getUserId())).isEmpty();
    }

    /**
     * Backs the per-user figures in the back-office list: one grouped query for a
     * whole page instead of a count per row.
     */
    @Test
    void summariseByUserIdsCountsAndDatesPerUser() {
        ActivityType type = activityTypeRepository.findAllByOrderByNameAsc().get(0);
        UserAuth busy = persistUser("busy@example.com");
        UserAuth quiet = persistUser("quiet@example.com");
        UserAuth idle = persistUser("idle@example.com");

        persistActivity(busy.getUserId(), type, LocalDate.of(2026, 8, 1), LocalDateTime.of(2026, 8, 1, 9, 0));
        persistActivity(busy.getUserId(), type, LocalDate.of(2026, 8, 4), LocalDateTime.of(2026, 8, 4, 9, 0));
        persistActivity(quiet.getUserId(), type, LocalDate.of(2026, 7, 2), LocalDateTime.of(2026, 7, 2, 9, 0));

        List<ActivityRepository.UserActivitySummary> summaries = activityRepository.summariseByUserIds(
                List.of(busy.getUserId(), quiet.getUserId(), idle.getUserId()));

        assertThat(summaries).hasSize(2); // the idle user simply has no row
        ActivityRepository.UserActivitySummary busySummary = summaries.stream()
                .filter(s -> s.getUserId().equals(busy.getUserId())).findFirst().orElseThrow();
        assertThat(busySummary.getTotal()).isEqualTo(2);
        assertThat(busySummary.getLastDay()).isEqualTo(LocalDate.of(2026, 8, 4));
    }

    // ---- PasswordResetTokenRepository ----

    private PasswordResetToken persistToken(Integer userId, String selector, LocalDateTime expiry) {
        PasswordResetToken token = new PasswordResetToken();
        token.setUserId(userId);
        token.setSelector(selector);
        token.setVerifierHash("verifier-hash");
        token.setExpirationTime(expiry);
        token.setCreatedAt(LocalDateTime.now());
        return tokenRepository.saveAndFlush(token);
    }

    @Test
    void findBySelectorAndFindByUserIdLocateTheToken() {
        UserAuth user = persistUser("reset@example.com");
        persistToken(user.getUserId(), "sel-123", LocalDateTime.now().plusMinutes(30));

        assertThat(tokenRepository.findBySelector("sel-123")).isPresent();
        assertThat(tokenRepository.findByUserId(user.getUserId())).isPresent();
        assertThat(tokenRepository.findBySelector("does-not-exist")).isEmpty();
    }

    @Test
    void deleteBySelectorRemovesOnlyTheMatchingToken() {
        UserAuth u1 = persistUser("del1@example.com");
        UserAuth u2 = persistUser("del2@example.com");
        persistToken(u1.getUserId(), "keep", LocalDateTime.now().plusMinutes(30));
        persistToken(u2.getUserId(), "drop", LocalDateTime.now().plusMinutes(30));

        tokenRepository.deleteBySelector("drop");
        tokenRepository.flush();

        assertThat(tokenRepository.findBySelector("drop")).isEmpty();
        assertThat(tokenRepository.findBySelector("keep")).isPresent();
    }

    @Test
    void deleteExpiredRemovesOnlyPastTokens() {
        UserAuth expiredUser = persistUser("expired@example.com");
        UserAuth freshUser = persistUser("fresh@example.com");
        LocalDateTime now = LocalDateTime.now();
        persistToken(expiredUser.getUserId(), "expired-sel", now.minusMinutes(5));
        persistToken(freshUser.getUserId(), "fresh-sel", now.plusMinutes(30));

        int deleted = tokenRepository.deleteExpired(now);
        tokenRepository.flush();

        assertThat(deleted).isEqualTo(1);
        assertThat(tokenRepository.findBySelector("expired-sel")).isEmpty();
        assertThat(tokenRepository.findBySelector("fresh-sel")).isPresent();
    }

    // ---- V9: start / end time ----

    /**
     * The V9 columns must round-trip a LocalDateTime unchanged (DATETIME, no
     * zone conversion). The persistence context is cleared so the value really
     * comes back from MySQL rather than from the first-level cache.
     */
    @Test
    void startAndEndTimeRoundTripThroughTheDatabase() {
        ActivityType type = activityTypeRepository.findAllByOrderByNameAsc().get(0);
        UserAuth owner = persistUser("times@example.com");
        Activity a = new Activity();
        a.setUserId(owner.getUserId());
        a.setActivityType(type);
        a.setActivityDate(LocalDate.of(2026, 8, 1));
        a.setStartTime(LocalDateTime.of(2026, 8, 1, 22, 30));
        a.setEndTime(LocalDateTime.of(2026, 8, 2, 0, 15));
        a.setDurationMins(105);
        Integer id = activityRepository.saveAndFlush(a).getId();
        entityManager.clear();

        Activity reloaded = activityRepository.findById(id).orElseThrow();

        assertThat(reloaded.getStartTime()).isEqualTo(LocalDateTime.of(2026, 8, 1, 22, 30));
        assertThat(reloaded.getEndTime()).isEqualTo(LocalDateTime.of(2026, 8, 2, 0, 15));
    }

    // ---- recent activities ----

    @Test
    void latestNamedActivitiesAreNewestFirstAndSkipUnnamedOnes() {
        ActivityType type = activityTypeRepository.findAllByOrderByNameAsc().get(0);
        UserAuth owner = persistUser("recent@example.com");
        UserAuth other = persistUser("recent-other@example.com");

        Activity older = persistActivity(owner.getUserId(), type, LocalDate.of(2026, 8, 1),
                LocalDateTime.of(2026, 8, 1, 8, 0));
        older.setName("Breakfast");
        activityRepository.saveAndFlush(older);
        Activity newer = persistActivity(owner.getUserId(), type, LocalDate.of(2026, 8, 2),
                LocalDateTime.of(2026, 8, 2, 8, 0));
        newer.setName("Gym");
        activityRepository.saveAndFlush(newer);
        // Unnamed (legacy) and someone else's: both excluded.
        persistActivity(owner.getUserId(), type, LocalDate.of(2026, 8, 3), LocalDateTime.of(2026, 8, 3, 8, 0));
        Activity foreign = persistActivity(other.getUserId(), type, LocalDate.of(2026, 8, 4),
                LocalDateTime.of(2026, 8, 4, 8, 0));
        foreign.setName("Not mine");
        activityRepository.saveAndFlush(foreign);

        List<Activity> result = activityRepository
                .findTop200ByUserIdAndNameIsNotNullOrderByCreatedAtDescIdDesc(owner.getUserId());

        assertThat(result).extracting(Activity::getId).containsExactly(newer.getId(), older.getId());
    }

    // ---- researcher data view: Specification, paging, summary, export ----

    private Activity researchRow(UserAuth user, ActivityType type, LocalDate day, int minutes,
                                 Integer pleasantness, String cost, String name, String details) {
        Activity a = new Activity();
        a.setUserId(user.getUserId());
        a.setActivityType(type);
        a.setActivityDate(day);
        a.setDurationMins(minutes);
        a.setPleasantness(pleasantness);
        a.setCostEuro(cost == null ? null : new BigDecimal(cost));
        a.setName(name);
        a.setDetails(details);
        a.setCreatedAt(day.atTime(12, 0));
        return activityRepository.saveAndFlush(a);
    }

    private ActivityFilter only(Integer userId) {
        return new ActivityFilter(userId, null, null, null, null, null, null, null, null);
    }

    private List<Integer> ids(ActivityFilter filter) {
        return adminService.listActivities(filter, "activityDate", "asc", 0, 200).items().stream()
                .map(AdminActivityResponse::activityId)
                .toList();
    }

    @Test
    void researcherViewFiltersSortsPagesAndSummarisesOnMySql() {
        List<ActivityType> types = activityTypeRepository.findAllByOrderByNameAsc();
        ActivityType first = types.get(0);   // in MySQL's own name order
        ActivityType second = types.get(1);
        UserAuth u1 = persistUser("research-1@example.com");
        UserAuth u2 = persistUser("research-2@example.com");

        Activity a1 = researchRow(u1, first, LocalDate.of(2026, 8, 1), 30, 2, "1.00", "Breakfast", "with 50% milk");
        Activity a2 = researchRow(u1, second, LocalDate.of(2026, 8, 2), 60, -1, "3.50", "Gym", null);
        Activity a3 = researchRow(u2, first, LocalDate.of(2026, 8, 3), 45, null, null, "Reading", "breakfast book");
        Activity a4 = researchRow(u2, second, LocalDate.of(2026, 9, 10), 15, 3, "10.00", "Dinner", null);

        // Each criterion on its own.
        assertThat(ids(only(u1.getUserId()))).containsExactly(a1.getId(), a2.getId());
        assertThat(ids(new ActivityFilter(null, LocalDate.of(2026, 8, 2), LocalDate.of(2026, 8, 3),
                null, null, null, null, null, null))).containsExactly(a2.getId(), a3.getId());
        assertThat(ids(new ActivityFilter(null, null, null, second.getId(),
                null, null, null, null, null))).containsExactly(a2.getId(), a4.getId());
        assertThat(ids(new ActivityFilter(null, null, null, null, 0, null,
                null, null, null))).containsExactly(a1.getId(), a4.getId());
        assertThat(ids(new ActivityFilter(null, null, null, null, -1, 2,
                null, null, null))).containsExactly(a1.getId(), a2.getId());
        assertThat(ids(new ActivityFilter(null, null, null, null, null, null,
                new BigDecimal("2"), new BigDecimal("5"), null))).containsExactly(a2.getId());
        // Case-insensitive, on name or details.
        assertThat(ids(new ActivityFilter(null, null, null, null, null, null,
                null, null, "BREAKFAST"))).containsExactly(a1.getId(), a3.getId());
        // "_" is a literal underscore, not a LIKE wildcard: nothing matches.
        assertThat(ids(new ActivityFilter(null, null, null, null, null, null,
                null, null, "_"))).isEmpty();
        assertThat(ids(new ActivityFilter(null, null, null, null, null, null,
                null, null, "50%"))).containsExactly(a1.getId());

        // Sorting through the association, with id as the tie-breaker, paged.
        AdminActivityPageResponse page0 = adminService.listActivities(ActivityFilter.none(), "activityType", "asc", 0, 2);
        AdminActivityPageResponse page1 = adminService.listActivities(ActivityFilter.none(), "activityType", "asc", 1, 2);
        assertThat(page0.items()).extracting(AdminActivityResponse::activityId).containsExactly(a1.getId(), a3.getId());
        assertThat(page1.items()).extracting(AdminActivityResponse::activityId).containsExactly(a2.getId(), a4.getId());
        assertThat(page0.totalItems()).isEqualTo(4);
        assertThat(page0.totalPages()).isEqualTo(2);

        // The summary covers the whole filtered set, not the page.
        AdminActivityPageResponse.Summary all = page0.summary();
        assertThat(all.totalActivities()).isEqualTo(4);
        assertThat(all.participants()).isEqualTo(2);
        assertThat(all.totalMinutes()).isEqualTo(150);
        assertThat(new BigDecimal(all.totalCostEuro())).isEqualByComparingTo("14.50");
        assertThat(all.averagePleasantness()).isEqualTo(4.0 / 3.0, org.assertj.core.data.Offset.offset(1e-3));

        AdminActivityPageResponse.Summary forU1 =
                adminService.listActivities(only(u1.getUserId()), null, null, 0, 1).summary();
        assertThat(forU1.totalActivities()).isEqualTo(2);
        assertThat(forU1.participants()).isEqualTo(1);
        assertThat(forU1.totalMinutes()).isEqualTo(90);
        assertThat(new BigDecimal(forU1.totalCostEuro())).isEqualByComparingTo("4.50");
        assertThat(forU1.averagePleasantness()).isEqualTo(0.5, org.assertj.core.data.Offset.offset(1e-3));

        AdminActivityPageResponse.Summary none = adminService.listActivities(
                new ActivityFilter(null, null, null, null, null, null, null, null, "_"), null, null, 0, 10).summary();
        assertThat(none.totalActivities()).isZero();
        assertThat(none.participants()).isZero();
        assertThat(none.totalMinutes()).isZero();
        assertThat(none.totalCostEuro()).isEqualTo("0.00");
        assertThat(none.averagePleasantness()).isNull();

        // Every documented sort key is a valid property path on MySQL.
        for (String key : List.of("activityDate", "startTime", "userId", "activityType", "durationMins",
                "pleasantness", "costEuro", "createdAt")) {
            assertThat(adminService.listActivities(ActivityFilter.none(), key, "desc", 0, 10).totalItems())
                    .isEqualTo(4);
        }

        // The export applies the same filter.
        String csv = adminService.exportActivitiesCsv(only(u2.getUserId()));
        String[] lines = csv.split("\r\n");
        assertThat(lines).hasSize(3);
        assertThat(lines[0]).endsWith(",recurrence,start_time,end_time,time_zone,created_at_utc,created_at_local");
        assertThat(lines[1]).startsWith(a3.getId() + "," + u2.getUserId() + ",2026-08-03,");
        assertThat(lines[2]).startsWith(a4.getId() + "," + u2.getUserId() + ",2026-09-10,");

        // Participants for the filter picker: ascending id, with their counts.
        List<ActivityRepository.UserActivitySummary> participants = activityRepository.summariseAllUsers();
        assertThat(participants).extracting(ActivityRepository.UserActivitySummary::getUserId)
                .containsSubsequence(u1.getUserId(), u2.getUserId())
                .isSorted();
        assertThat(participants).filteredOn(p -> p.getUserId().equals(u1.getUserId()))
                .singleElement().extracting(ActivityRepository.UserActivitySummary::getTotal).isEqualTo(2L);
    }
}
