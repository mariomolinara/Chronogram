package it.unicas.chronogram.admin;

import it.unicas.chronogram.admin.dto.AdminActivityFiltersResponse;
import it.unicas.chronogram.admin.dto.AdminActivityPageResponse;
import it.unicas.chronogram.admin.dto.AdminActivityResponse;
import it.unicas.chronogram.admin.dto.AdminStatsResponse;
import it.unicas.chronogram.admin.dto.UpdateAdminCredentialsRequest;
import it.unicas.chronogram.common.TimeZones;
import it.unicas.chronogram.common.exception.ApiExceptions.ResourceNotFoundException;
import it.unicas.chronogram.common.exception.ApiExceptions.ValidationException;
import it.unicas.chronogram.config.ChronogramProperties;
import it.unicas.chronogram.domain.Activity;
import it.unicas.chronogram.domain.Role;
import it.unicas.chronogram.domain.UserAuth;
import it.unicas.chronogram.domain.UserProfile;
import it.unicas.chronogram.repository.ActivityFilter;
import it.unicas.chronogram.repository.ActivityRepository;
import it.unicas.chronogram.repository.ActivityRepositoryCustom;
import it.unicas.chronogram.repository.ActivitySpecifications;
import it.unicas.chronogram.repository.ActivityTypeRepository;
import it.unicas.chronogram.repository.DailyCount;
import it.unicas.chronogram.repository.LoginEventRepository;
import it.unicas.chronogram.repository.UserAuthRepository;
import it.unicas.chronogram.repository.UserProfileRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Read-only reporting and data export for the back office, plus the one write the
 * administrator is allowed to perform on itself (email / password).
 */
@Service
public class AdminService {

    private static final Logger log = LoggerFactory.getLogger(AdminService.class);
    private static final int RECENT_ACTIVITY_DAYS = 7;

    static final String DEFAULT_ACTIVITY_SORT = "activityDate";
    static final int DEFAULT_ACTIVITY_PAGE_SIZE = 50;
    static final int MAX_ACTIVITY_PAGE_SIZE = 200;

    /**
     * Public sort keys of the data view mapped to entity properties. A closed
     * list: the key is client input and must never reach the query unchecked.
     * {@code activityType} sorts by category name, which is what a reader expects.
     */
    static final Map<String, String> ACTIVITY_SORT_FIELDS = orderedMap(
            "activityDate", "activityDate",
            "startTime", "startTime",
            "userId", "userId",
            "activityType", "activityType.name",
            "durationMins", "durationMins",
            "pleasantness", "pleasantness",
            "costEuro", "costEuro",
            "createdAt", "createdAt");

    private final UserAuthRepository userAuthRepository;
    private final UserProfileRepository userProfileRepository;
    private final ActivityRepository activityRepository;
    private final ActivityTypeRepository activityTypeRepository;
    private final LoginEventRepository loginEventRepository;
    private final PasswordEncoder passwordEncoder;
    private final ChronogramProperties properties;

    public AdminService(UserAuthRepository userAuthRepository,
                        UserProfileRepository userProfileRepository,
                        ActivityRepository activityRepository,
                        ActivityTypeRepository activityTypeRepository,
                        LoginEventRepository loginEventRepository,
                        PasswordEncoder passwordEncoder,
                        ChronogramProperties properties) {
        this.userAuthRepository = userAuthRepository;
        this.userProfileRepository = userProfileRepository;
        this.activityRepository = activityRepository;
        this.activityTypeRepository = activityTypeRepository;
        this.loginEventRepository = loginEventRepository;
        this.passwordEncoder = passwordEncoder;
        this.properties = properties;
    }

    // ---- dashboard ----

    @Transactional(readOnly = true)
    public AdminStatsResponse stats() {
        ChronogramProperties.Stats config = properties.getStats();
        LocalDate today = LocalDate.now();
        LocalDateTime startOfToday = today.atStartOfDay();

        // Windows are counted in whole calendar days ending today: a 10-day window
        // starts at midnight 9 days ago, so "today" is one of the ten.
        LocalDateTime activeSince = startOfToday.minusDays(config.getActiveWindowDays() - 1L);
        LocalDateTime regularSince = startOfToday.minusDays(config.getRegularWindowDays() - 1L);

        // The built-in administrator is an operator, not a study participant.
        long totalUsers = Math.max(0, userAuthRepository.count() - userAuthRepository.countByRole(Role.ADMIN));

        long activeUsers = loginEventRepository.countDistinctUsersSince(activeSince);
        long regularUsers = loginEventRepository.countUsersActiveOnAtLeastDistinctDays(
                regularSince, config.getRegularWindowDays());

        long totalActivities = activityRepository.count();

        LocalDate distributionFrom = today.minusDays(config.getDistributionDays() - 1L);
        List<AdminStatsResponse.DailyPoint> daily = fillGaps(
                activityRepository.countPerDaySince(distributionFrom), distributionFrom, today);

        // Queried separately rather than summed from `daily`: the distribution
        // window is configurable and could be shorter than seven days.
        LocalDate recentFrom = today.minusDays(RECENT_ACTIVITY_DAYS - 1L);
        long activitiesLastWeek = activityRepository.countPerDaySince(recentFrom).stream()
                .mapToLong(DailyCount::getTotal)
                .sum();

        return new AdminStatsResponse(totalUsers, activeUsers, regularUsers, totalActivities,
                activitiesLastWeek, config.getActiveWindowDays(), config.getRegularWindowDays(), daily);
    }

    /**
     * Turns the sparse per-day counts from SQL into a continuous series: a chart
     * with missing days would compress the gaps and misrepresent the trend.
     */
    private static List<AdminStatsResponse.DailyPoint> fillGaps(List<DailyCount> counts,
                                                                LocalDate from,
                                                                LocalDate to) {
        Map<LocalDate, Long> byDay = counts.stream()
                .collect(Collectors.toMap(DailyCount::getDay, DailyCount::getTotal, Long::sum, HashMap::new));

        List<AdminStatsResponse.DailyPoint> series = new ArrayList<>();
        for (LocalDate day = from; !day.isAfter(to); day = day.plusDays(1)) {
            series.add(new AdminStatsResponse.DailyPoint(day, byDay.getOrDefault(day, 0L)));
        }
        return series;
    }

    // ---- CSV export ----

    /**
     * Activity records, pseudonymised: the numeric {@code user_id} is the only
     * link to a person, so the file can be analysed without carrying identities.
     * Join it with the users export on {@code user_id} when that is needed.
     * <p>
     * {@code activity_name} and {@code details} are free text typed by the
     * participant and may therefore contain personal references: the file is
     * pseudonymised, not anonymous. New columns are appended after the original
     * ones so that scripts reading the export by position keep working
     * ({@code start_time} / {@code end_time}, empty for activities logged with
     * a duration only; then the time-zone columns).
     * <p>
     * {@code created_at} is the server's wall-clock time, as it always was.
     * {@code time_zone} is the participant's device zone when the entry was
     * logged, {@code created_at_utc} the same moment as an absolute instant and
     * {@code created_at_local} the same moment on the participant's clock. The
     * last is empty, like {@code time_zone}, for entries logged before the zone
     * was recorded: it is never estimated. {@code start_time} / {@code end_time}
     * are already on the participant's clock and need no conversion.
     * <p>
     * {@code filter} restricts the rows exactly as in {@link #listActivities};
     * {@link ActivityFilter#none()} exports everything.
     */
    @Transactional(readOnly = true)
    public String exportActivitiesCsv(ActivityFilter filter) {
        validate(filter);
        CsvWriter csv = new CsvWriter(List.of(
                "activity_id", "user_id", "activity_date", "activity_type",
                "duration_mins", "pleasantness", "location", "cost_euro", "created_at",
                "activity_name", "details", "recurrence", "start_time", "end_time",
                "time_zone", "created_at_utc", "created_at_local"));

        // Same order as before filters existed, so an unfiltered export is unchanged.
        Sort order = Sort.by(Sort.Order.asc("activityDate"), Sort.Order.asc("id"));
        for (Activity activity : activityRepository.findAll(ActivitySpecifications.matching(filter), order)) {
            csv.writeRow(
                    activity.getId(),
                    activity.getUserId(),
                    activity.getActivityDate(),
                    activity.getActivityType() == null ? null : activity.getActivityType().getName(),
                    activity.getDurationMins(),
                    activity.getPleasantness(),
                    activity.getLocation(),
                    activity.getCostEuro(),
                    activity.getCreatedAt(),
                    activity.getName(),
                    activity.getDetails(),
                    activity.getRecurrence(),
                    activity.getStartTime(),
                    activity.getEndTime(),
                    activity.getTimeZone(),
                    TimeZones.toInstant(activity.getCreatedAt()),
                    TimeZones.inZone(activity.getCreatedAt(), activity.getTimeZone()));
        }
        return csv.toCsv();
    }

    // ---- researcher data view ----

    /**
     * One page of activities matching {@code filter}, plus totals over the whole
     * filtered set. List, totals and CSV export share
     * {@link ActivitySpecifications#matching}, so they always describe the same rows.
     *
     * @param sort one of {@link #ACTIVITY_SORT_FIELDS}' keys, default activityDate
     * @param dir  asc or desc, default desc
     */
    @Transactional(readOnly = true)
    public AdminActivityPageResponse listActivities(ActivityFilter filter, String sort, String dir,
                                                    Integer page, Integer size) {
        validate(filter);
        String sortKey = StringUtils.hasText(sort) ? sort.trim() : DEFAULT_ACTIVITY_SORT;
        String property = ACTIVITY_SORT_FIELDS.get(sortKey);
        if (property == null) {
            throw new ValidationException("Invalid sort field '" + sortKey + "'. Allowed: "
                    + String.join(", ", ACTIVITY_SORT_FIELDS.keySet()) + ".");
        }
        Sort.Direction direction = parseDirection(dir);
        int pageIndex = page == null || page < 0 ? 0 : page;
        int pageSize = size == null ? DEFAULT_ACTIVITY_PAGE_SIZE
                : Math.max(1, Math.min(size, MAX_ACTIVITY_PAGE_SIZE));

        // Secondary order on id: without it rows that tie on the primary key
        // (same day, same user...) could move between pages from one call to the next.
        Sort order = Sort.by(new Sort.Order(direction, property), new Sort.Order(direction, "id"));
        Specification<Activity> spec = ActivitySpecifications.matching(filter);

        Page<Activity> result = activityRepository.findAll(spec, PageRequest.of(pageIndex, pageSize, order));
        List<AdminActivityResponse> items = result.getContent().stream()
                .map(AdminActivityResponse::from)
                .toList();

        return new AdminActivityPageResponse(items, pageIndex, pageSize,
                result.getTotalElements(), result.getTotalPages(),
                toSummary(activityRepository.summarise(spec)));
    }

    /** Options for the filter controls of the data view. */
    @Transactional(readOnly = true)
    public AdminActivityFiltersResponse activityFilters() {
        List<AdminActivityFiltersResponse.Participant> participants = activityRepository.summariseAllUsers()
                .stream()
                .map(s -> new AdminActivityFiltersResponse.Participant(s.getUserId(), s.getTotal()))
                .toList();
        List<AdminActivityFiltersResponse.ActivityTypeOption> types = activityTypeRepository.findAllByOrderByNameAsc()
                .stream()
                .map(t -> new AdminActivityFiltersResponse.ActivityTypeOption(t.getId(), t.getName()))
                .toList();
        return new AdminActivityFiltersResponse(participants, types);
    }

    private static void validate(ActivityFilter filter) {
        if (filter != null && filter.from() != null && filter.to() != null && filter.from().isAfter(filter.to())) {
            throw new ValidationException("'from' must not be after 'to'.");
        }
    }

    private static Sort.Direction parseDirection(String dir) {
        if (!StringUtils.hasText(dir)) {
            return Sort.Direction.DESC;
        }
        return switch (dir.trim().toLowerCase(Locale.ROOT)) {
            case "asc" -> Sort.Direction.ASC;
            case "desc" -> Sort.Direction.DESC;
            default -> throw new ValidationException("Invalid sort direction '" + dir.trim() + "'. Allowed: asc, desc.");
        };
    }

    private static AdminActivityPageResponse.Summary toSummary(ActivityRepositoryCustom.ActivityTotals totals) {
        BigDecimal cost = totals.totalCostEuro() == null
                ? BigDecimal.ZERO.setScale(2)
                : totals.totalCostEuro();
        return new AdminActivityPageResponse.Summary(
                totals.activities(),
                totals.participants(),
                totals.totalMinutes() == null ? 0L : totals.totalMinutes(),
                cost.toPlainString(),
                // No activities, or none with a pleasantness: nothing to average.
                totals.activities() == 0 ? null : totals.averagePleasantness());
    }

    /**
     * Account and profile data, one row per participant. Contains personal data -
     * the administrator account itself is excluded, as it is not a participant.
     */
    @Transactional(readOnly = true)
    public String exportUsersCsv() {
        Map<Integer, UserProfile> profiles = userProfileRepository.findAll().stream()
                .collect(Collectors.toMap(UserProfile::getUserId, Function.identity(), (a, b) -> a));

        CsvWriter csv = new CsvWriter(List.of(
                "user_id", "email", "name", "surname", "phone", "gender", "birthday", "address",
                "weekly_income", "weekly_income_other", "weekly_home_cost", "notes",
                "registered_at", "last_login", "account_status"));

        for (UserAuth user : userAuthRepository.findAllByOrderByUserIdAsc()) {
            if (user.getRole() == Role.ADMIN) {
                continue;
            }
            UserProfile profile = profiles.get(user.getUserId());
            csv.writeRow(
                    user.getUserId(),
                    user.getEmail(),
                    profile == null ? null : profile.getName(),
                    profile == null ? null : profile.getSurname(),
                    profile == null ? null : profile.getPhone(),
                    profile == null ? null : profile.getGender(),
                    profile == null ? null : profile.getBirthday(),
                    profile == null ? null : profile.getAddress(),
                    profile == null ? null : profile.getWeeklyIncome(),
                    profile == null ? null : profile.getWeeklyIncomeOther(),
                    profile == null ? null : profile.getWeeklyHomeCost(),
                    profile == null ? null : profile.getNotes(),
                    user.getCreatedAt(),
                    user.getLastLogin(),
                    user.getAccountStatus());
        }
        return csv.toCsv();
    }

    // ---- self-service credentials ----

    /**
     * Changes the administrator's own email and/or password. Role, system flag and
     * active state are intentionally not editable here: the built-in account must
     * stay an enabled administrator, and nothing in the API can remove it.
     *
     * @return true if the email changed, so the caller knows the current token's
     *         subject is stale and the session has to be re-established.
     */
    @Transactional
    public boolean updateOwnCredentials(Integer adminUserId, UpdateAdminCredentialsRequest request) {
        UserAuth admin = userAuthRepository.findById(adminUserId)
                .orElseThrow(() -> new ResourceNotFoundException("Account not found."));

        if (!passwordEncoder.matches(request.currentPassword(), admin.getPasswordHash())) {
            throw new ValidationException("Current password is not correct.");
        }

        String newEmail = trimToNull(request.newEmail());
        String newPassword = trimToNull(request.newPassword());
        if (newEmail == null && newPassword == null) {
            throw new ValidationException("Provide a new email, a new password, or both.");
        }

        boolean emailChanged = false;
        if (newEmail != null && !newEmail.equalsIgnoreCase(admin.getEmail())) {
            if (userAuthRepository.existsByEmailIgnoreCase(newEmail)) {
                throw new ValidationException("That email is already in use.");
            }
            admin.setEmail(newEmail);
            emailChanged = true;
        }

        if (newPassword != null) {
            if (passwordEncoder.matches(newPassword, admin.getPasswordHash())) {
                throw new ValidationException("The new password must differ from the current one.");
            }
            admin.setPasswordHash(passwordEncoder.encode(newPassword));
            admin.setMustChangePassword(false);
        }

        admin.setUpdatedAt(LocalDateTime.now());
        userAuthRepository.save(admin);
        log.info("Administrator {} updated its credentials (emailChanged={}, passwordChanged={}).",
                admin.getEmail(), emailChanged, newPassword != null);
        return emailChanged;
    }

    private static Map<String, String> orderedMap(String... keyValues) {
        Map<String, String> map = new LinkedHashMap<>();
        for (int i = 0; i < keyValues.length; i += 2) {
            map.put(keyValues[i], keyValues[i + 1]);
        }
        return Collections.unmodifiableMap(map);
    }

    private static String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
