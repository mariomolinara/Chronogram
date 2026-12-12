package it.unicas.chronogram.admin;

import it.unicas.chronogram.admin.dto.AdminActivityFiltersResponse;
import it.unicas.chronogram.admin.dto.AdminActivityPageResponse;
import it.unicas.chronogram.admin.dto.AdminActivityResponse;
import it.unicas.chronogram.admin.dto.AdminStatsResponse;
import it.unicas.chronogram.admin.dto.UpdateAdminCredentialsRequest;
import it.unicas.chronogram.common.exception.ApiExceptions.ValidationException;
import it.unicas.chronogram.config.ChronogramProperties;
import it.unicas.chronogram.domain.Activity;
import it.unicas.chronogram.domain.ActivityType;
import it.unicas.chronogram.domain.Role;
import it.unicas.chronogram.domain.UserAuth;
import it.unicas.chronogram.domain.UserProfile;
import it.unicas.chronogram.repository.ActivityFilter;
import it.unicas.chronogram.repository.ActivityRepository;
import it.unicas.chronogram.repository.ActivityRepositoryCustom;
import it.unicas.chronogram.repository.ActivityTypeRepository;
import it.unicas.chronogram.repository.DailyCount;
import it.unicas.chronogram.repository.LoginEventRepository;
import it.unicas.chronogram.repository.UserAuthRepository;
import it.unicas.chronogram.repository.UserProfileRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Unit tests for the back-office service: the dashboard arithmetic (which
 * windows are queried, who is excluded from the counts, how gaps in the series
 * are filled), CSV shape and escaping, and the guards around the one write the
 * administrator may perform on itself.
 */
@ExtendWith(MockitoExtension.class)
class AdminServiceTest {

    @Mock private UserAuthRepository userAuthRepository;
    @Mock private UserProfileRepository userProfileRepository;
    @Mock private ActivityRepository activityRepository;
    @Mock private ActivityTypeRepository activityTypeRepository;
    @Mock private LoginEventRepository loginEventRepository;
    @Mock private PasswordEncoder passwordEncoder;

    private ChronogramProperties properties;
    private AdminService adminService;

    @BeforeEach
    void setUp() {
        properties = new ChronogramProperties();
        adminService = new AdminService(userAuthRepository, userProfileRepository, activityRepository,
                activityTypeRepository, loginEventRepository, passwordEncoder, properties);
    }

    private static DailyCount dailyCount(LocalDate day, long total) {
        return new DailyCount() {
            @Override public LocalDate getDay() {
                return day;
            }

            @Override public long getTotal() {
                return total;
            }
        };
    }

    // ---- stats ----

    @Test
    void statsExcludeAdminAccountsFromTheUserCount() {
        when(userAuthRepository.count()).thenReturn(12L);
        when(userAuthRepository.countByRole(Role.ADMIN)).thenReturn(1L);
        when(activityRepository.count()).thenReturn(340L);
        when(activityRepository.countPerDaySince(any())).thenReturn(List.of());

        AdminStatsResponse stats = adminService.stats();

        assertThat(stats.totalUsers()).isEqualTo(11);
        assertThat(stats.totalActivities()).isEqualTo(340);
    }

    @Test
    void statsQueryTheConfiguredActivityAndRegularityWindows() {
        properties.getStats().setActiveWindowDays(10);
        properties.getStats().setRegularWindowDays(7);
        when(activityRepository.countPerDaySince(any())).thenReturn(List.of());
        when(loginEventRepository.countDistinctUsersSince(any())).thenReturn(4L);
        when(loginEventRepository.countUsersActiveOnAtLeastDistinctDays(any(), anyInt())).thenReturn(2L);

        AdminStatsResponse stats = adminService.stats();

        // Windows are inclusive of today: 10 days back means midnight 9 days ago.
        LocalDateTime expectedActiveSince = LocalDate.now().atStartOfDay().minusDays(9);
        LocalDateTime expectedRegularSince = LocalDate.now().atStartOfDay().minusDays(6);
        verify(loginEventRepository).countDistinctUsersSince(expectedActiveSince);
        verify(loginEventRepository).countUsersActiveOnAtLeastDistinctDays(expectedRegularSince, 7);

        assertThat(stats.activeUsers()).isEqualTo(4);
        assertThat(stats.regularUsers()).isEqualTo(2);
        assertThat(stats.activeWindowDays()).isEqualTo(10);
        assertThat(stats.regularWindowDays()).isEqualTo(7);
    }

    @Test
    void dailySeriesIsContinuousAndFillsMissingDaysWithZero() {
        properties.getStats().setDistributionDays(5);
        LocalDate today = LocalDate.now();
        // Only two of the five days have data; the rest must still appear.
        when(activityRepository.countPerDaySince(any()))
                .thenReturn(List.of(dailyCount(today.minusDays(3), 7), dailyCount(today, 2)));

        List<AdminStatsResponse.DailyPoint> series = adminService.stats().dailyActivities();

        assertThat(series).hasSize(5);
        assertThat(series.get(0).day()).isEqualTo(today.minusDays(4));
        assertThat(series.get(series.size() - 1).day()).isEqualTo(today);
        assertThat(series.stream().map(AdminStatsResponse.DailyPoint::count))
                .containsExactly(0L, 7L, 0L, 0L, 2L);
    }

    // ---- CSV ----

    @Test
    void activityCsvIsPseudonymisedAndQuotesEmbeddedSeparators() {
        ActivityType type = new ActivityType();
        type.setName("Leisure");

        Activity activity = new Activity();
        activity.setId(9);
        activity.setUserId(42);
        activity.setActivityDate(LocalDate.of(2026, 8, 1));
        activity.setActivityType(type);
        activity.setDurationMins(45);
        activity.setPleasantness(3);
        activity.setLocation("Rome, Italy");
        activity.setCostEuro(new BigDecimal("12.50"));
        activity.setName("Dinner, with friends");
        activity.setDetails("He said \"great\"");
        activity.setRecurrence("E");
        when(activityRepository.findAll(anySpec(), any(Sort.class))).thenReturn(List.of(activity));

        String csv = adminService.exportActivitiesCsv(ActivityFilter.none());
        String[] lines = csv.split("\r\n");

        assertThat(lines[0]).startsWith("activity_id,user_id,activity_date,activity_type");
        // No email anywhere: the numeric id is the only link back to a person.
        assertThat(csv).doesNotContain("@");
        // The comma inside the location must not become a column break.
        assertThat(lines[1]).contains("\"Rome, Italy\"");
        assertThat(lines[1]).startsWith("9,42,2026-08-01,Leisure,45,3,");
        // Regression: the participant's own name / notes / recurrence used to be
        // missing from the export (they were never stored). Appended last, so the
        // position of the original columns is unchanged.
        // start_time / end_time come after them, empty for a duration-only activity;
        // then the time-zone columns, empty too for a row with no zone or timestamp.
        assertThat(lines[0]).endsWith("created_at,activity_name,details,recurrence,start_time,end_time,"
                + "time_zone,created_at_utc,created_at_local");
        assertThat(lines[1]).endsWith(",\"Dinner, with friends\",\"He said \"\"great\"\"\",E,,,,,");
    }

    @Test
    void userCsvSkipsAdministratorsAndToleratesMissingProfiles() {
        UserAuth participant = new UserAuth();
        participant.setUserId(42);
        participant.setEmail("ada@example.com");
        participant.setRole(Role.USER);

        UserAuth admin = new UserAuth();
        admin.setUserId(1);
        admin.setEmail("admin@example.com");
        admin.setRole(Role.ADMIN);

        UserProfile profile = new UserProfile();
        profile.setUserId(42);
        profile.setName("Ada");
        profile.setSurname("Lovelace");

        when(userAuthRepository.findAllByOrderByUserIdAsc()).thenReturn(List.of(admin, participant));
        when(userProfileRepository.findAll()).thenReturn(List.of(profile));

        String csv = adminService.exportUsersCsv();

        assertThat(csv).contains("ada@example.com").contains("Ada,Lovelace");
        assertThat(csv).doesNotContain("admin@example.com");
    }

    // ---- credentials ----

    private UserAuth adminAccount() {
        UserAuth admin = new UserAuth();
        admin.setUserId(1);
        admin.setEmail("admin@example.com");
        admin.setPasswordHash("stored-hash");
        admin.setRole(Role.ADMIN);
        admin.setSystemAccount(true);
        admin.setMustChangePassword(true);
        return admin;
    }

    @Test
    void credentialsUpdateRequiresTheCurrentPassword() {
        UserAuth admin = adminAccount();
        when(userAuthRepository.findById(1)).thenReturn(Optional.of(admin));
        when(passwordEncoder.matches("wrong", "stored-hash")).thenReturn(false);

        assertThatThrownBy(() -> adminService.updateOwnCredentials(1,
                new UpdateAdminCredentialsRequest("wrong", null, "brand-new-password")))
                .isInstanceOf(ValidationException.class);

        verify(userAuthRepository, never()).save(any());
    }

    @Test
    void changingPasswordClearsTheForcedChangeFlag() {
        UserAuth admin = adminAccount();
        when(userAuthRepository.findById(1)).thenReturn(Optional.of(admin));
        when(passwordEncoder.matches("initial-password", "stored-hash")).thenReturn(true);
        when(passwordEncoder.matches("brand-new-password", "stored-hash")).thenReturn(false);
        when(passwordEncoder.encode("brand-new-password")).thenReturn("new-hash");

        boolean emailChanged = adminService.updateOwnCredentials(1,
                new UpdateAdminCredentialsRequest("initial-password", null, "brand-new-password"));

        assertThat(emailChanged).isFalse();
        assertThat(admin.getPasswordHash()).isEqualTo("new-hash");
        assertThat(admin.isMustChangePassword()).isFalse();
        // The account must remain the system administrator.
        assertThat(admin.getRole()).isEqualTo(Role.ADMIN);
        assertThat(admin.isSystemAccount()).isTrue();
        verify(userAuthRepository).save(admin);
    }

    @Test
    void changingEmailReportsThatTheSessionMustBeReestablished() {
        UserAuth admin = adminAccount();
        when(userAuthRepository.findById(1)).thenReturn(Optional.of(admin));
        when(passwordEncoder.matches(eq("initial-password"), anyString())).thenReturn(true);
        when(userAuthRepository.existsByEmailIgnoreCase("new@example.com")).thenReturn(false);

        boolean emailChanged = adminService.updateOwnCredentials(1,
                new UpdateAdminCredentialsRequest("initial-password", "new@example.com", null));

        assertThat(emailChanged).isTrue();
        assertThat(admin.getEmail()).isEqualTo("new@example.com");
    }

    @Test
    void emailAlreadyInUseIsRejected() {
        UserAuth admin = adminAccount();
        when(userAuthRepository.findById(1)).thenReturn(Optional.of(admin));
        when(passwordEncoder.matches(eq("initial-password"), anyString())).thenReturn(true);
        when(userAuthRepository.existsByEmailIgnoreCase("taken@example.com")).thenReturn(true);

        assertThatThrownBy(() -> adminService.updateOwnCredentials(1,
                new UpdateAdminCredentialsRequest("initial-password", "taken@example.com", null)))
                .isInstanceOf(ValidationException.class);
    }

    @Test
    void anEmptyChangeIsRejected() {
        UserAuth admin = adminAccount();
        when(userAuthRepository.findById(1)).thenReturn(Optional.of(admin));
        when(passwordEncoder.matches(eq("initial-password"), anyString())).thenReturn(true);

        assertThatThrownBy(() -> adminService.updateOwnCredentials(1,
                new UpdateAdminCredentialsRequest("initial-password", "  ", null)))
                .isInstanceOf(ValidationException.class);
    }

    // ---- activities CSV: times and filters ----

    private static Specification<Activity> anySpec() {
        return org.mockito.ArgumentMatchers.<Specification<Activity>>any();
    }

    private static Activity activity(int id, int userId) {
        ActivityType type = new ActivityType();
        type.setId(3);
        type.setName("Work");
        Activity a = new Activity();
        a.setId(id);
        a.setUserId(userId);
        a.setActivityType(type);
        a.setActivityDate(LocalDate.of(2026, 8, 1));
        a.setDurationMins(105);
        a.setPleasantness(2);
        a.setCostEuro(new BigDecimal("4.00"));
        a.setName("Sleep");
        a.setCreatedAt(LocalDateTime.of(2026, 8, 2, 7, 0));
        return a;
    }

    @Test
    void activityCsvHeaderKeepsEveryOriginalColumnInPlace() {
        when(activityRepository.findAll(anySpec(), any(Sort.class))).thenReturn(List.of());

        String header = adminService.exportActivitiesCsv(ActivityFilter.none()).split("\r\n")[0];

        assertThat(header).isEqualTo("activity_id,user_id,activity_date,activity_type,duration_mins,"
                + "pleasantness,location,cost_euro,created_at,activity_name,details,recurrence,"
                + "start_time,end_time,time_zone,created_at_utc,created_at_local");
    }

    @Test
    void activityCsvWritesStartAndEndTimeAfterTheOriginalColumns() {
        Activity a = activity(9, 42);
        a.setStartTime(LocalDateTime.of(2026, 8, 1, 22, 30));
        a.setEndTime(LocalDateTime.of(2026, 8, 2, 0, 15));
        when(activityRepository.findAll(anySpec(), any(Sort.class))).thenReturn(List.of(a));

        String row = adminService.exportActivitiesCsv(ActivityFilter.none()).split("\r\n")[1];

        // No zone on this row: time_zone and created_at_local stay empty, while
        // created_at_utc is always there (it only needs the server's own zone).
        assertThat(row).contains(",Sleep,,,2026-08-01T22:30,2026-08-02T00:15,,");
        assertThat(row).endsWith("Z,");
    }

    @Test
    void activityCsvConvertsCreatedAtToTheParticipantsClock() {
        // 8 December, 17:57:19 UTC: 18:57 in Rome, 23:27 in India. Built from the
        // instant so the test does not depend on the zone of the machine running it.
        Instant loggedAt = Instant.parse("2026-12-08T17:57:19Z");
        Activity a = activity(9, 42);
        a.setCreatedAt(LocalDateTime.ofInstant(loggedAt, ZoneId.systemDefault()));
        a.setTimeZone("Asia/Kolkata");
        when(activityRepository.findAll(anySpec(), any(Sort.class))).thenReturn(List.of(a));

        String row = adminService.exportActivitiesCsv(ActivityFilter.none()).split("\r\n")[1];

        assertThat(row).endsWith(",Asia/Kolkata,2026-12-08T17:57:19Z,2026-12-08T23:27:19");
    }

    @Test
    void activityCsvLeavesTheLocalTimeEmptyWhenTheZoneIsUnknown() {
        Activity a = activity(9, 42);
        a.setCreatedAt(LocalDateTime.ofInstant(Instant.parse("2026-12-08T17:57:19Z"), ZoneId.systemDefault()));
        a.setTimeZone("Not/AZone");
        when(activityRepository.findAll(anySpec(), any(Sort.class))).thenReturn(List.of(a));

        String row = adminService.exportActivitiesCsv(ActivityFilter.none()).split("\r\n")[1];

        // Never a guessed conversion: the stored text is exported as it is, the
        // converted time is left empty.
        assertThat(row).endsWith(",Not/AZone,2026-12-08T17:57:19Z,");
    }

    @Test
    void activityCsvKeepsTheHistoricalOrderOldestDayFirst() {
        when(activityRepository.findAll(anySpec(), any(Sort.class))).thenReturn(List.of());
        ArgumentCaptor<Sort> sort = ArgumentCaptor.forClass(Sort.class);

        adminService.exportActivitiesCsv(ActivityFilter.none());

        verify(activityRepository).findAll(anySpec(), sort.capture());
        assertThat(sort.getValue()).isEqualTo(Sort.by(Sort.Order.asc("activityDate"), Sort.Order.asc("id")));
    }

    @Test
    void filteredActivityCsvRejectsAnInvertedDateRange() {
        ActivityFilter inverted = new ActivityFilter(null, LocalDate.of(2026, 8, 5), LocalDate.of(2026, 8, 1),
                null, null, null, null, null, null);

        assertThatThrownBy(() -> adminService.exportActivitiesCsv(inverted))
                .isInstanceOf(ValidationException.class)
                .hasMessageContaining("from");
        verify(activityRepository, never()).findAll(anySpec(), any(Sort.class));
    }

    // ---- researcher data view ----

    private static ActivityRepositoryCustom.ActivityTotals totals(long n, long users, Long minutes,
                                                                  String cost, Double avg) {
        return new ActivityRepositoryCustom.ActivityTotals(n, users, minutes,
                cost == null ? null : new BigDecimal(cost), avg);
    }

    private void stubPage(List<Activity> content, long total) {
        when(activityRepository.findAll(anySpec(), any(Pageable.class))).thenAnswer(inv ->
                new PageImpl<>(content, inv.getArgument(1, Pageable.class), total));
    }

    private void stubEmptySummary() {
        when(activityRepository.summarise(anySpec())).thenReturn(totals(0, 0, null, null, null));
    }

    private Pageable capturedPageable() {
        ArgumentCaptor<Pageable> pageable = ArgumentCaptor.forClass(Pageable.class);
        verify(activityRepository).findAll(anySpec(), pageable.capture());
        return pageable.getValue();
    }

    @Test
    void activityListDefaultsToNewestDayFirstFiftyPerPage() {
        stubPage(List.of(), 0);
        stubEmptySummary();

        AdminActivityPageResponse response = adminService.listActivities(ActivityFilter.none(), null, null, null, null);

        Pageable pageable = capturedPageable();
        assertThat(pageable.getPageNumber()).isZero();
        assertThat(pageable.getPageSize()).isEqualTo(50);
        // Stable secondary order on id, in the same direction.
        assertThat(pageable.getSort()).isEqualTo(Sort.by(Sort.Order.desc("activityDate"), Sort.Order.desc("id")));
        assertThat(response.page()).isZero();
        assertThat(response.size()).isEqualTo(50);
    }

    @Test
    void activityListMapsSortKeysToEntityProperties() {
        stubPage(List.of(), 0);
        stubEmptySummary();

        adminService.listActivities(ActivityFilter.none(), "activityType", "ASC", 2, 10);

        Pageable pageable = capturedPageable();
        assertThat(pageable.getPageNumber()).isEqualTo(2);
        assertThat(pageable.getSort())
                .isEqualTo(Sort.by(Sort.Order.asc("activityType.name"), Sort.Order.asc("id")));
    }

    @Test
    void everyDocumentedSortKeyIsAccepted() {
        stubPage(List.of(), 0);
        stubEmptySummary();

        for (String key : List.of("activityDate", "startTime", "userId", "activityType", "durationMins",
                "pleasantness", "costEuro", "createdAt")) {
            AdminActivityPageResponse response = adminService.listActivities(ActivityFilter.none(), key, "asc", 0, 10);
            assertThat(response).isNotNull();
        }
    }

    @Test
    void activityListClampsPageAndSize() {
        stubPage(List.of(), 0);
        stubEmptySummary();

        AdminActivityPageResponse big = adminService.listActivities(ActivityFilter.none(), null, null, -3, 1000);
        AdminActivityPageResponse tiny = adminService.listActivities(ActivityFilter.none(), null, null, 0, 0);

        assertThat(big.page()).isZero();
        assertThat(big.size()).isEqualTo(200);
        assertThat(tiny.size()).isEqualTo(1);
    }

    @Test
    void activityListRejectsAnUnknownSortField() {
        assertThatThrownBy(() -> adminService.listActivities(ActivityFilter.none(), "email", null, null, null))
                .isInstanceOf(ValidationException.class)
                .hasMessageContaining("sort");
        verify(activityRepository, never()).findAll(anySpec(), any(Pageable.class));
    }

    @Test
    void activityListRejectsAnUnknownDirection() {
        assertThatThrownBy(() -> adminService.listActivities(ActivityFilter.none(), null, "up", null, null))
                .isInstanceOf(ValidationException.class)
                .hasMessageContaining("direction");
    }

    @Test
    void activityListRejectsAnInvertedDateRange() {
        ActivityFilter inverted = new ActivityFilter(null, LocalDate.of(2026, 8, 5), LocalDate.of(2026, 8, 1),
                null, null, null, null, null, null);

        assertThatThrownBy(() -> adminService.listActivities(inverted, null, null, null, null))
                .isInstanceOf(ValidationException.class);
        verify(activityRepository, never()).summarise(anySpec());
    }

    @Test
    void activityListAcceptsASingleDayRange() {
        stubPage(List.of(), 0);
        stubEmptySummary();
        LocalDate day = LocalDate.of(2026, 8, 1);

        AdminActivityPageResponse response = adminService.listActivities(
                new ActivityFilter(null, day, day, null, null, null, null, null, null), null, null, null, null);

        assertThat(response.items()).isEmpty();
    }

    /** List and summary must be computed from the very same predicate. */
    @Test
    void summaryAndPageShareTheSameSpecification() {
        stubPage(List.of(), 0);
        stubEmptySummary();

        adminService.listActivities(new ActivityFilter(42, null, null, null, null, null, null, null, "gym"),
                null, null, null, null);

        @SuppressWarnings("unchecked")
        ArgumentCaptor<Specification<Activity>> listSpec = ArgumentCaptor.forClass(Specification.class);
        @SuppressWarnings("unchecked")
        ArgumentCaptor<Specification<Activity>> summarySpec = ArgumentCaptor.forClass(Specification.class);
        verify(activityRepository).findAll(listSpec.capture(), any(Pageable.class));
        verify(activityRepository).summarise(summarySpec.capture());
        assertThat(listSpec.getValue()).isSameAs(summarySpec.getValue());
    }

    @Test
    void activityListMapsItemsPagingAndSummary() {
        Activity a = activity(9, 42);
        a.setStartTime(LocalDateTime.of(2026, 8, 1, 22, 30));
        a.setEndTime(LocalDateTime.of(2026, 8, 2, 0, 15));
        stubPage(List.of(a), 3);
        when(activityRepository.summarise(anySpec())).thenReturn(totals(3, 2, 135L, "7.50", 1.5));

        AdminActivityPageResponse response = adminService.listActivities(ActivityFilter.none(), null, null, 0, 1);

        assertThat(response.totalItems()).isEqualTo(3);
        assertThat(response.totalPages()).isEqualTo(3);
        AdminActivityResponse item = response.items().get(0);
        assertThat(item.activityId()).isEqualTo(9);
        assertThat(item.userId()).isEqualTo(42);
        assertThat(item.activityTypeId()).isEqualTo(3);
        assertThat(item.activityTypeName()).isEqualTo("Work");
        assertThat(item.startTime()).isEqualTo(LocalDateTime.of(2026, 8, 1, 22, 30));
        assertThat(item.endTime()).isEqualTo(LocalDateTime.of(2026, 8, 2, 0, 15));
        assertThat(item.costEuro()).isEqualTo("4.00");
        assertThat(item.toString()).doesNotContain("@"); // pseudonymised: no email

        AdminActivityPageResponse.Summary summary = response.summary();
        assertThat(summary.totalActivities()).isEqualTo(3);
        assertThat(summary.participants()).isEqualTo(2);
        assertThat(summary.totalMinutes()).isEqualTo(135);
        assertThat(summary.totalCostEuro()).isEqualTo("7.50");
        assertThat(summary.averagePleasantness()).isEqualTo(1.5);
    }

    @Test
    void summaryOfAnEmptySelectionHasZeroTotalsAndNoAverage() {
        stubPage(List.of(), 0);
        stubEmptySummary();

        AdminActivityPageResponse.Summary summary =
                adminService.listActivities(ActivityFilter.none(), null, null, null, null).summary();

        assertThat(summary.totalActivities()).isZero();
        assertThat(summary.participants()).isZero();
        assertThat(summary.totalMinutes()).isZero();
        assertThat(summary.totalCostEuro()).isEqualTo("0.00");
        assertThat(summary.averagePleasantness()).isNull();
    }

    @Test
    void summaryAverageIsNullWhenNoMatchingActivityHasAPleasantness() {
        stubPage(List.of(), 2);
        when(activityRepository.summarise(anySpec())).thenReturn(totals(2, 1, 60L, null, null));

        AdminActivityPageResponse.Summary summary =
                adminService.listActivities(ActivityFilter.none(), null, null, null, null).summary();

        assertThat(summary.averagePleasantness()).isNull();
        assertThat(summary.totalCostEuro()).isEqualTo("0.00");
        assertThat(summary.totalMinutes()).isEqualTo(60);
    }

    @Test
    void filtersListParticipantsWithActivitiesAndTheCategories() {
        when(activityRepository.summariseAllUsers()).thenReturn(List.of(userSummary(7, 12), userSummary(9, 1)));
        ActivityType sleep = new ActivityType();
        sleep.setId(8);
        sleep.setName("Sleep/Rest");
        when(activityTypeRepository.findAllByOrderByNameAsc()).thenReturn(List.of(sleep));

        AdminActivityFiltersResponse filters = adminService.activityFilters();

        assertThat(filters.participants()).containsExactly(
                new AdminActivityFiltersResponse.Participant(7, 12),
                new AdminActivityFiltersResponse.Participant(9, 1));
        assertThat(filters.activityTypes()).containsExactly(
                new AdminActivityFiltersResponse.ActivityTypeOption(8, "Sleep/Rest"));
    }

    private static ActivityRepository.UserActivitySummary userSummary(int userId, long total) {
        return new ActivityRepository.UserActivitySummary() {
            @Override public Integer getUserId() {
                return userId;
            }

            @Override public long getTotal() {
                return total;
            }

            @Override public LocalDate getLastDay() {
                return null;
            }
        };
    }
}
