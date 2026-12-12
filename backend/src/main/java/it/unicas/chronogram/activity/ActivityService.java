package it.unicas.chronogram.activity;

import it.unicas.chronogram.activity.dto.*;
import it.unicas.chronogram.common.TimeZones;
import it.unicas.chronogram.common.exception.ApiExceptions.ResourceNotFoundException;
import it.unicas.chronogram.common.exception.ApiExceptions.ValidationException;
import it.unicas.chronogram.domain.Activity;
import it.unicas.chronogram.domain.ActivityType;
import it.unicas.chronogram.repository.ActivityRepository;
import it.unicas.chronogram.repository.ActivityTypeRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Business logic for activity CRUD and the activity-type catalog. Ownership is
 * always enforced against the authenticated user id.
 */
@Service
public class ActivityService {

    private static final Logger log = LoggerFactory.getLogger(ActivityService.class);

    /** Longest accepted start-to-end span. */
    static final long MAX_SPAN_MINUTES = 24 * 60;
    static final int DEFAULT_RECENT_LIMIT = 8;
    static final int MAX_RECENT_LIMIT = 20;

    /** Start time when recorded, otherwise creation time; nulls last, then id. */
    private static final Comparator<Activity> CHRONOLOGICAL = Comparator
            .comparing((Activity a) -> a.getStartTime() != null ? a.getStartTime() : a.getCreatedAt(),
                    Comparator.nullsLast(Comparator.naturalOrder()))
            .thenComparing(Activity::getId, Comparator.nullsLast(Comparator.naturalOrder()));

    private final ActivityRepository activityRepository;
    private final ActivityTypeRepository activityTypeRepository;

    public ActivityService(ActivityRepository activityRepository,
                           ActivityTypeRepository activityTypeRepository) {
        this.activityRepository = activityRepository;
        this.activityTypeRepository = activityTypeRepository;
    }

    @Transactional
    public ActivityResponse create(Integer userId, CreateActivityRequest req) {
        ActivityType type = requireActivityType(req.activityTypeId());
        LocalDateTime now = LocalDateTime.now();

        Activity activity = new Activity();
        activity.setUserId(userId);
        activity.setActivityType(type);
        // "Today" on the participant's clock when the device zone is known:
        // near midnight the server's day can be the wrong one for them.
        String zone = TimeZones.normalizeZoneId(req.timeZone());
        activity.setActivityDate(zone != null ? LocalDate.now(ZoneId.of(zone)) : LocalDate.now());
        activity.setDurationMins(req.durationMins());
        // Times, when sent, override the two lines above: they are the better
        // source for both the duration and the day the activity belongs to.
        applyTimes(activity, req.startTime(), req.endTime());
        activity.setPleasantness(req.pleasantness());
        activity.setLocation(req.location());
        activity.setCostEuro(parseCost(req.costEuro()));
        activity.setName(trimToNull(req.name()));
        activity.setDetails(trimToNull(req.details()));
        activity.setRecurrence(normalizeRecurrence(req.recurrence()));
        // Recorded at creation only: an edit made later, possibly from another
        // zone, must not rewrite where the participant was when they logged it.
        activity.setTimeZone(zone);
        activity.setCreatedAt(now);
        activity.setUpdatedAt(now);

        Activity saved = activityRepository.save(activity);
        log.info("Activity created with id={} for user_id={}", saved.getId(), userId);
        return ActivityResponse.from(saved);
    }

    @Transactional
    public ActivityResponse update(Integer userId, UpdateActivityRequest req) {
        Activity activity = activityRepository.findByIdAndUserId(req.activityId(), userId)
                .orElseThrow(() -> new ResourceNotFoundException("Activity not found or access denied."));

        if (req.activityTypeId() != null) {
            activity.setActivityType(requireActivityType(req.activityTypeId()));
        }
        if (req.durationMins() != null) {
            activity.setDurationMins(req.durationMins());
        }
        // After durationMins on purpose: when times are sent, they win.
        applyTimes(activity, req.startTime(), req.endTime());
        if (req.pleasantness() != null) {
            activity.setPleasantness(req.pleasantness());
        }
        if (req.location() != null) {
            activity.setLocation(req.location());
        }
        if (req.costEuro() != null) {
            activity.setCostEuro(parseCost(req.costEuro()));
        }
        // Same partial-update rule as the fields above: null means "not sent".
        // An empty string is a deliberate clear (the user emptied the notes).
        // Name and recurrence only from a form that showed the stored values:
        // older clients send the category's name / flag here (see the DTO).
        boolean trusted = req.sendsTrustworthyNameAndRecurrence();
        if (trusted && req.name() != null) {
            activity.setName(trimToNull(req.name()));
        }
        if (req.details() != null) {
            activity.setDetails(trimToNull(req.details()));
        }
        if (trusted && req.recurrence() != null) {
            activity.setRecurrence(normalizeRecurrence(req.recurrence()));
        }
        activity.setUpdatedAt(LocalDateTime.now());

        Activity saved = activityRepository.save(activity);
        log.info("Activity id={} updated for user_id={}", saved.getId(), userId);
        return ActivityResponse.from(saved);
    }

    @Transactional
    public void delete(Integer userId, Integer activityId) {
        Activity activity = activityRepository.findByIdAndUserId(activityId, userId)
                .orElseThrow(() -> new ResourceNotFoundException("Activity not found or access denied."));
        activityRepository.delete(activity);
        log.info("Activity id={} deleted for user_id={}", activityId, userId);
    }

    /**
     * The day's activities in chronological order: by start time where the
     * participant recorded one, by creation time for legacy rows without times.
     * Sorted here rather than in SQL - a day holds a handful of rows, and a
     * COALESCE ordering would be one more query only CI could verify.
     */
    @Transactional(readOnly = true)
    public List<ActivityResponse> listByDate(Integer userId, String activityDate) {
        LocalDate date = parseDate(activityDate);
        return activityRepository.findByUserIdAndActivityDateOrderByCreatedAtAsc(userId, date)
                .stream()
                .sorted(CHRONOLOGICAL)
                .map(ActivityResponse::from)
                .toList();
    }

    /**
     * Distinct activities the user logged recently, most recent first, so that a
     * repeated activity can be re-logged in one tap. Two entries are the same
     * activity when they share the (trimmed, case-insensitive) name and the
     * category; the most recent occurrence wins.
     */
    @Transactional(readOnly = true)
    public List<RecentActivityResponse> recent(Integer userId, Integer limit) {
        int max = limit == null ? DEFAULT_RECENT_LIMIT
                : Math.max(1, Math.min(limit, MAX_RECENT_LIMIT));

        Map<RecentKey, RecentActivityResponse> unique = new LinkedHashMap<>();
        for (Activity a : activityRepository.findTop200ByUserIdAndNameIsNotNullOrderByCreatedAtDescIdDesc(userId)) {
            String name = trimToNull(a.getName());
            if (name == null) {
                continue;
            }
            Integer typeId = a.getActivityType() == null ? null : a.getActivityType().getId();
            RecentKey key = new RecentKey(name.toLowerCase(Locale.ROOT), typeId);
            unique.putIfAbsent(key, RecentActivityResponse.from(a));
            if (unique.size() >= max) {
                break;
            }
        }
        return List.copyOf(unique.values());
    }

    @Transactional(readOnly = true)
    public List<ActivityTypeResponse> listTypes() {
        return activityTypeRepository.findAllByOrderByNameAsc()
                .stream()
                .map(ActivityTypeResponse::from)
                .toList();
    }

    /** De-duplication key for {@link #recent}: normalised name plus category. */
    private record RecentKey(String name, Integer activityTypeId) {
    }

    /**
     * Applies a start / end pair, or nothing when both are null. When both are
     * present they become the source of truth for {@code durationMins} and
     * {@code activityDate}. Times are local wall-clock values and are stored
     * as-is.
     */
    private static void applyTimes(Activity activity, LocalDateTime start, LocalDateTime end) {
        if (start == null && end == null) {
            return;
        }
        if (start == null || end == null) {
            throw new ValidationException("Start time and end time must be provided together.");
        }
        if (!end.isAfter(start)) {
            throw new ValidationException("End time must be after start time.");
        }
        long minutes = Duration.between(start, end).toMinutes();
        if (minutes > MAX_SPAN_MINUTES) {
            throw new ValidationException("An activity cannot last more than 24 hours.");
        }
        // Lenient by a whole day: the participant's clock and the server's may
        // sit in different time zones, and the time is never converted.
        if (start.isAfter(LocalDateTime.now().plusDays(1))) {
            throw new ValidationException("Start time cannot be in the future.");
        }
        activity.setStartTime(start);
        activity.setEndTime(end);
        activity.setDurationMins((int) minutes);
        activity.setActivityDate(start.toLocalDate());
    }

    private ActivityType requireActivityType(Integer activityTypeId) {
        return activityTypeRepository.findById(activityTypeId)
                .orElseThrow(() -> new ValidationException("Invalid activity type ID: " + activityTypeId));
    }

    private LocalDate parseDate(String value) {
        if (value == null || value.isBlank()) {
            return LocalDate.now();
        }
        try {
            return LocalDate.parse(value);
        } catch (DateTimeParseException e) {
            throw new ValidationException("Invalid date format. Expected format: YYYY-MM-DD.");
        }
    }

    private static String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    /** Stored upper-case so exports never mix "r" and "R". */
    private static String normalizeRecurrence(String value) {
        String trimmed = trimToNull(value);
        return trimmed == null ? null : trimmed.toUpperCase(Locale.ROOT);
    }

    private BigDecimal parseCost(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            BigDecimal cost = new BigDecimal(value.trim());
            if (cost.signum() < 0) {
                throw new ValidationException("Cost must be non-negative.");
            }
            return cost;
        } catch (NumberFormatException e) {
            throw new ValidationException("Invalid cost format.");
        }
    }
}
