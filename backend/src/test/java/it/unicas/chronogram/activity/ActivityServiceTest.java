package it.unicas.chronogram.activity;

import it.unicas.chronogram.activity.dto.ActivityResponse;
import it.unicas.chronogram.activity.dto.ActivityTypeResponse;
import it.unicas.chronogram.activity.dto.CreateActivityRequest;
import it.unicas.chronogram.activity.dto.RecentActivityResponse;
import it.unicas.chronogram.activity.dto.UpdateActivityRequest;
import it.unicas.chronogram.common.TimeZones;
import it.unicas.chronogram.common.exception.ApiExceptions.ResourceNotFoundException;
import it.unicas.chronogram.common.exception.ApiExceptions.ValidationException;
import it.unicas.chronogram.domain.Activity;
import it.unicas.chronogram.domain.ActivityType;
import it.unicas.chronogram.repository.ActivityRepository;
import it.unicas.chronogram.repository.ActivityTypeRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ActivityServiceTest {

    @Mock private ActivityRepository activityRepository;
    @Mock private ActivityTypeRepository activityTypeRepository;

    @InjectMocks private ActivityService activityService;

    private ActivityType type(int id) {
        ActivityType t = new ActivityType();
        t.setId(id);
        t.setName("Work");
        t.setDescription("Working");
        t.setInstrumental(true);
        t.setRoutinary(false);
        return t;
    }

    // ---- create ----

    @Test
    void createPersistsActivityWithCurrentDateAndOwner() {
        when(activityTypeRepository.findById(3)).thenReturn(Optional.of(type(3)));
        when(activityRepository.save(any(Activity.class))).thenAnswer(inv -> {
            Activity a = inv.getArgument(0);
            a.setId(100);
            return a;
        });

        CreateActivityRequest req = new CreateActivityRequest(3, 60, 2, "Office", "12.50", "  Team meeting ", "Weekly sync", "r", null, null, null);
        ActivityResponse response = activityService.create(55, req);

        ArgumentCaptor<Activity> captor = ArgumentCaptor.forClass(Activity.class);
        verify(activityRepository).save(captor.capture());
        Activity saved = captor.getValue();
        assertThat(saved.getUserId()).isEqualTo(55);
        assertThat(saved.getActivityDate()).isEqualTo(LocalDate.now());
        assertThat(saved.getDurationMins()).isEqualTo(60);
        assertThat(saved.getCostEuro()).isEqualByComparingTo(new BigDecimal("12.50"));
        assertThat(saved.getActivityType().getId()).isEqualTo(3);
        // Regression: these three were collected by the form and silently dropped.
        assertThat(saved.getName()).isEqualTo("Team meeting");
        assertThat(saved.getDetails()).isEqualTo("Weekly sync");
        assertThat(saved.getRecurrence()).isEqualTo("R");

        assertThat(response.name()).isEqualTo("Team meeting");
        assertThat(response.details()).isEqualTo("Weekly sync");
        assertThat(response.recurrence()).isEqualTo("R");
        assertThat(response.activityId()).isEqualTo(100);
        assertThat(response.activityTypeName()).isEqualTo("Work");
        assertThat(response.costEuro()).isEqualTo("12.50");
    }

    @Test
    void createRejectsUnknownActivityType() {
        when(activityTypeRepository.findById(999)).thenReturn(Optional.empty());

        CreateActivityRequest req = new CreateActivityRequest(999, 30, 0, null, null, null, null, null, null, null, null);
        assertThatThrownBy(() -> activityService.create(55, req))
                .isInstanceOf(ValidationException.class)
                .hasMessageContaining("Invalid activity type");
        verify(activityRepository, never()).save(any());
    }

    @Test
    void createRejectsNegativeCost() {
        when(activityTypeRepository.findById(3)).thenReturn(Optional.of(type(3)));

        CreateActivityRequest req = new CreateActivityRequest(3, 30, 0, null, "-5", null, null, null, null, null, null);
        assertThatThrownBy(() -> activityService.create(55, req))
                .isInstanceOf(ValidationException.class)
                .hasMessageContaining("non-negative");
        verify(activityRepository, never()).save(any());
    }

    @Test
    void createRejectsNonNumericCost() {
        when(activityTypeRepository.findById(3)).thenReturn(Optional.of(type(3)));

        CreateActivityRequest req = new CreateActivityRequest(3, 30, 0, null, "abc", null, null, null, null, null, null);
        assertThatThrownBy(() -> activityService.create(55, req))
                .isInstanceOf(ValidationException.class)
                .hasMessageContaining("Invalid cost format");
    }

    @Test
    void createAllowsNullCost() {
        when(activityTypeRepository.findById(3)).thenReturn(Optional.of(type(3)));
        when(activityRepository.save(any(Activity.class))).thenAnswer(inv -> inv.getArgument(0));

        CreateActivityRequest req = new CreateActivityRequest(3, 30, 0, null, null, null, null, null, null, null, null);
        ActivityResponse response = activityService.create(55, req);

        assertThat(response.costEuro()).isNull();
    }

    // ---- update ----

    private Activity ownedActivity() {
        Activity a = new Activity();
        a.setId(200);
        a.setUserId(55);
        a.setActivityType(type(3));
        a.setDurationMins(30);
        a.setPleasantness(0);
        return a;
    }

    @Test
    void updateAppliesOnlyNonNullFields() {
        Activity existing = ownedActivity();
        when(activityRepository.findByIdAndUserId(200, 55)).thenReturn(Optional.of(existing));
        when(activityRepository.save(any(Activity.class))).thenAnswer(inv -> inv.getArgument(0));

        // only duration is provided; the rest stay untouched
        UpdateActivityRequest req = new UpdateActivityRequest(200, null, 90, null, null, null, null, null, null, null, null, null);
        activityService.update(55, req);

        assertThat(existing.getDurationMins()).isEqualTo(90);
        assertThat(existing.getPleasantness()).isEqualTo(0);
        assertThat(existing.getActivityType().getId()).isEqualTo(3); // unchanged
    }

    // ---- device time zone ----

    @Test
    void createStoresTheDeviceTimeZoneAndReturnsTheAbsoluteCreationInstant() {
        when(activityTypeRepository.findById(3)).thenReturn(Optional.of(type(3)));
        when(activityRepository.save(any(Activity.class))).thenAnswer(inv -> inv.getArgument(0));

        CreateActivityRequest req = new CreateActivityRequest(3, 30, 0, null, null, "Lunch", null, "R",
                null, null, "  Asia/Kolkata ");
        ActivityResponse response = activityService.create(55, req);

        ArgumentCaptor<Activity> captor = ArgumentCaptor.forClass(Activity.class);
        verify(activityRepository).save(captor.capture());
        assertThat(captor.getValue().getTimeZone()).isEqualTo("Asia/Kolkata");
        assertThat(response.timeZone()).isEqualTo("Asia/Kolkata");
        // The same moment as createdAt, but unambiguous for a client in any zone.
        assertThat(response.createdAtUtc())
                .isEqualTo(TimeZones.toInstant(captor.getValue().getCreatedAt()).toString())
                .endsWith("Z");
    }

    @Test
    void aDurationOnlyActivityIsDatedOnTheParticipantsDayNotTheServers() {
        when(activityTypeRepository.findById(3)).thenReturn(Optional.of(type(3)));
        when(activityRepository.save(any(Activity.class))).thenAnswer(inv -> inv.getArgument(0));
        // UTC+14: for most of the day its date is ahead of any server's.
        ZoneId farEast = ZoneId.of("Pacific/Kiritimati");

        LocalDate before = LocalDate.now(farEast);
        CreateActivityRequest req = new CreateActivityRequest(3, 30, 0, null, null, "Lunch", null, "R",
                null, null, "Pacific/Kiritimati");
        ActivityResponse response = activityService.create(55, req);
        LocalDate after = LocalDate.now(farEast);

        // Either side of the call, in case midnight falls in between.
        assertThat(response.activityDate()).isIn(before, after);
    }

    @Test
    void createDropsAnUnknownTimeZoneInsteadOfRejectingTheActivity() {
        when(activityTypeRepository.findById(3)).thenReturn(Optional.of(type(3)));
        when(activityRepository.save(any(Activity.class))).thenAnswer(inv -> inv.getArgument(0));

        for (String odd : new String[] {"Mars/Olympus", "+05:30", "", "   ", null}) {
            CreateActivityRequest req = new CreateActivityRequest(3, 30, 0, null, null, "Lunch", null, "R",
                    null, null, odd);

            assertThat(activityService.create(55, req).timeZone()).as("zone '%s'", odd).isNull();
        }
    }

    @Test
    void updateNeverChangesTheTimeZoneRecordedAtCreation() {
        Activity existing = ownedActivity();
        existing.setTimeZone("Asia/Kolkata");
        when(activityRepository.findByIdAndUserId(200, 55)).thenReturn(Optional.of(existing));
        when(activityRepository.save(any(Activity.class))).thenAnswer(inv -> inv.getArgument(0));

        UpdateActivityRequest req = new UpdateActivityRequest(200, null, 90, null, null, null, null, null, null, null, null, null);

        assertThat(activityService.update(55, req).timeZone()).isEqualTo("Asia/Kolkata");
    }

    @Test
    void createStoresBlankTextFieldsAsNull() {
        when(activityTypeRepository.findById(3)).thenReturn(Optional.of(type(3)));
        when(activityRepository.save(any(Activity.class))).thenAnswer(inv -> inv.getArgument(0));

        // A client that predates the fields sends nothing; an emptied form sends "".
        CreateActivityRequest req = new CreateActivityRequest(3, 30, 0, null, null, "   ", "", "", null, null, null);
        ActivityResponse response = activityService.create(55, req);

        assertThat(response.name()).isNull();
        assertThat(response.details()).isNull();
        assertThat(response.recurrence()).isNull();
    }

    @Test
    void updateChangesNameDetailsAndRecurrence() {
        Activity existing = ownedActivity();
        existing.setName("Old name");
        existing.setDetails("Old notes");
        existing.setRecurrence("R");
        when(activityRepository.findByIdAndUserId(200, 55)).thenReturn(Optional.of(existing));
        when(activityRepository.save(any(Activity.class))).thenAnswer(inv -> inv.getArgument(0));

        // details "" = the user cleared the notes; it must not be read as "not sent".
        UpdateActivityRequest req = new UpdateActivityRequest(200, null, null, null, null, null,
                "Gym", "", "e", null, null, 2);
        activityService.update(55, req);

        assertThat(existing.getName()).isEqualTo("Gym");
        assertThat(existing.getDetails()).isNull();
        assertThat(existing.getRecurrence()).isEqualTo("E");
    }

    /**
     * Clients that predate the stored name (installed Android builds, stale
     * browser tabs) pre-fill their edit form with the category name and the
     * category's recurrence flag. Their update must not overwrite the real ones.
     */
    @Test
    void updateFromALegacyFormKeepsStoredNameAndRecurrence() {
        Activity existing = ownedActivity();
        existing.setName("Team meeting");
        existing.setDetails("Old notes");
        existing.setRecurrence("E");
        when(activityRepository.findByIdAndUserId(200, 55)).thenReturn(Optional.of(existing));
        when(activityRepository.save(any(Activity.class))).thenAnswer(inv -> inv.getArgument(0));

        // What the old edit form sends: name = category name, recurrence = category flag.
        UpdateActivityRequest req = new UpdateActivityRequest(200, null, 45, 1, null, null,
                "Work", "New notes", "R", null, null, null);
        activityService.update(55, req);

        assertThat(existing.getName()).isEqualTo("Team meeting");
        assertThat(existing.getRecurrence()).isEqualTo("E");
        // Everything the old form really lets the user edit still applies.
        assertThat(existing.getDetails()).isEqualTo("New notes");
        assertThat(existing.getDurationMins()).isEqualTo(45);
        assertThat(existing.getPleasantness()).isEqualTo(1);
    }

    @Test
    void updateLeavesNameDetailsAndRecurrenceAloneWhenNotSent() {
        Activity existing = ownedActivity();
        existing.setName("Breakfast");
        existing.setDetails("At the bar");
        existing.setRecurrence("R");
        when(activityRepository.findByIdAndUserId(200, 55)).thenReturn(Optional.of(existing));
        when(activityRepository.save(any(Activity.class))).thenAnswer(inv -> inv.getArgument(0));

        UpdateActivityRequest req = new UpdateActivityRequest(200, null, 90, null, null, null, null, null, null, null, null, null);
        activityService.update(55, req);

        assertThat(existing.getName()).isEqualTo("Breakfast");
        assertThat(existing.getDetails()).isEqualTo("At the bar");
        assertThat(existing.getRecurrence()).isEqualTo("R");
    }

    @Test
    void updateChangesActivityTypeWhenProvided() {
        Activity existing = ownedActivity();
        when(activityRepository.findByIdAndUserId(200, 55)).thenReturn(Optional.of(existing));
        when(activityTypeRepository.findById(9)).thenReturn(Optional.of(type(9)));
        when(activityRepository.save(any(Activity.class))).thenAnswer(inv -> inv.getArgument(0));

        UpdateActivityRequest req = new UpdateActivityRequest(200, 9, null, null, null, null, null, null, null, null, null, null);
        activityService.update(55, req);

        assertThat(existing.getActivityType().getId()).isEqualTo(9);
    }

    @Test
    void updateFailsWhenActivityNotOwned() {
        when(activityRepository.findByIdAndUserId(200, 77)).thenReturn(Optional.empty());

        UpdateActivityRequest req = new UpdateActivityRequest(200, null, 90, null, null, null, null, null, null, null, null, null);
        assertThatThrownBy(() -> activityService.update(77, req))
                .isInstanceOf(ResourceNotFoundException.class);
        verify(activityRepository, never()).save(any());
    }

    @Test
    void updateRejectsInvalidTypeWithoutSaving() {
        Activity existing = ownedActivity();
        when(activityRepository.findByIdAndUserId(200, 55)).thenReturn(Optional.of(existing));
        when(activityTypeRepository.findById(999)).thenReturn(Optional.empty());

        UpdateActivityRequest req = new UpdateActivityRequest(200, 999, null, null, null, null, null, null, null, null, null, null);
        assertThatThrownBy(() -> activityService.update(55, req))
                .isInstanceOf(ValidationException.class);
        verify(activityRepository, never()).save(any());
    }

    // ---- delete ----

    @Test
    void deleteRemovesOwnedActivity() {
        Activity existing = ownedActivity();
        when(activityRepository.findByIdAndUserId(200, 55)).thenReturn(Optional.of(existing));

        activityService.delete(55, 200);

        verify(activityRepository).delete(existing);
    }

    @Test
    void deleteFailsWhenNotOwned() {
        when(activityRepository.findByIdAndUserId(200, 77)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> activityService.delete(77, 200))
                .isInstanceOf(ResourceNotFoundException.class);
        verify(activityRepository, never()).delete(any(Activity.class));
    }

    // ---- listByDate ----

    @Test
    void listByDateParsesIsoDate() {
        Activity a = ownedActivity();
        when(activityRepository.findByUserIdAndActivityDateOrderByCreatedAtAsc(55, LocalDate.of(2026, 7, 31)))
                .thenReturn(List.of(a));

        List<ActivityResponse> result = activityService.listByDate(55, "2026-07-31");

        assertThat(result).hasSize(1);
        assertThat(result.get(0).activityId()).isEqualTo(200);
    }

    @Test
    void listByDateDefaultsToTodayWhenBlank() {
        when(activityRepository.findByUserIdAndActivityDateOrderByCreatedAtAsc(55, LocalDate.now()))
                .thenReturn(List.of());

        List<ActivityResponse> result = activityService.listByDate(55, "  ");

        assertThat(result).isEmpty();
        verify(activityRepository).findByUserIdAndActivityDateOrderByCreatedAtAsc(55, LocalDate.now());
    }

    @Test
    void listByDateRejectsInvalidDateFormat() {
        assertThatThrownBy(() -> activityService.listByDate(55, "31-07-2026"))
                .isInstanceOf(ValidationException.class)
                .hasMessageContaining("YYYY-MM-DD");
    }

    // ---- listTypes ----

    @Test
    void listTypesMapsToResponses() {
        when(activityTypeRepository.findAllByOrderByNameAsc()).thenReturn(List.of(type(3), type(9)));

        List<ActivityTypeResponse> result = activityService.listTypes();

        assertThat(result).hasSize(2);
        assertThat(result.get(0).name()).isEqualTo("Work");
        assertThat(result.get(0).isInstrumental()).isTrue();
    }

    // ---- start / end time ----

    private CreateActivityRequest createWithTimes(Integer durationMins, LocalDateTime start, LocalDateTime end) {
        return new CreateActivityRequest(3, durationMins, 1, null, null, "Sleep", null, "R", start, end, null);
    }

    private void stubCreate() {
        when(activityTypeRepository.findById(3)).thenReturn(Optional.of(type(3)));
    }

    private void stubSave() {
        when(activityRepository.save(any(Activity.class))).thenAnswer(inv -> inv.getArgument(0));
    }

    @Test
    void createWithTimesDerivesDurationAndDateFromThem() {
        stubCreate();
        stubSave();
        // Crosses midnight: the activity belongs to the day it started.
        LocalDateTime start = LocalDate.now().minusDays(2).atTime(22, 30);
        LocalDateTime end = start.plusMinutes(105);

        // durationMins sent by the client is ignored when times are present.
        ActivityResponse response = activityService.create(55, createWithTimes(5, start, end));

        ArgumentCaptor<Activity> captor = ArgumentCaptor.forClass(Activity.class);
        verify(activityRepository).save(captor.capture());
        Activity saved = captor.getValue();
        assertThat(saved.getStartTime()).isEqualTo(start);
        assertThat(saved.getEndTime()).isEqualTo(end);
        assertThat(saved.getDurationMins()).isEqualTo(105);
        assertThat(saved.getActivityDate()).isEqualTo(start.toLocalDate());
        assertThat(response.startTime()).isEqualTo(start);
        assertThat(response.endTime()).isEqualTo(end);
    }

    @Test
    void createWithoutTimesKeepsTheLegacyBehaviour() {
        stubCreate();
        stubSave();

        ActivityResponse response = activityService.create(55, createWithTimes(40, null, null));

        assertThat(response.durationMins()).isEqualTo(40);
        assertThat(response.activityDate()).isEqualTo(LocalDate.now());
        assertThat(response.startTime()).isNull();
        assertThat(response.endTime()).isNull();
    }

    @Test
    void createRejectsAStartTimeWithoutEndTime() {
        stubCreate();
        LocalDateTime start = LocalDateTime.now().minusHours(2);

        assertThatThrownBy(() -> activityService.create(55, createWithTimes(30, start, null)))
                .isInstanceOf(ValidationException.class)
                .hasMessageContaining("together");
        verify(activityRepository, never()).save(any());
    }

    @Test
    void createRejectsAnEndTimeWithoutStartTime() {
        stubCreate();
        LocalDateTime end = LocalDateTime.now().minusHours(2);

        assertThatThrownBy(() -> activityService.create(55, createWithTimes(30, null, end)))
                .isInstanceOf(ValidationException.class)
                .hasMessageContaining("together");
        verify(activityRepository, never()).save(any());
    }

    @Test
    void createRejectsAnEndTimeEqualToTheStartTime() {
        stubCreate();
        LocalDateTime start = LocalDateTime.now().minusHours(2);

        assertThatThrownBy(() -> activityService.create(55, createWithTimes(30, start, start)))
                .isInstanceOf(ValidationException.class)
                .hasMessageContaining("End time must be after start time");
    }

    @Test
    void createRejectsAnEndTimeBeforeTheStartTime() {
        stubCreate();
        LocalDateTime start = LocalDateTime.now().minusHours(2);

        assertThatThrownBy(() -> activityService.create(55, createWithTimes(30, start, start.minusMinutes(1))))
                .isInstanceOf(ValidationException.class)
                .hasMessageContaining("End time must be after start time");
    }

    @Test
    void createRejectsASpanLongerThan24Hours() {
        stubCreate();
        LocalDateTime start = LocalDateTime.now().minusDays(3);

        assertThatThrownBy(() -> activityService.create(55, createWithTimes(30, start, start.plusMinutes(1441))))
                .isInstanceOf(ValidationException.class)
                .hasMessageContaining("24 hours");
    }

    @Test
    void createAcceptsExactly24Hours() {
        stubCreate();
        stubSave();
        LocalDateTime start = LocalDateTime.now().minusDays(3).withSecond(0).withNano(0);

        ActivityResponse response = activityService.create(55, createWithTimes(null, start, start.plusMinutes(1440)));

        assertThat(response.durationMins()).isEqualTo(1440);
    }

    @Test
    void createRejectsAStartTimeMoreThanOneDayAhead() {
        stubCreate();
        LocalDateTime start = LocalDateTime.now().plusDays(1).plusHours(1);

        assertThatThrownBy(() -> activityService.create(55, createWithTimes(30, start, start.plusMinutes(30))))
                .isInstanceOf(ValidationException.class)
                .hasMessageContaining("future");
    }

    @Test
    void createToleratesAStartTimeSlightlyAheadOfTheServerClock() {
        // Participant in a time zone ahead of the server: allowed, on purpose.
        stubCreate();
        stubSave();
        LocalDateTime start = LocalDateTime.now().plusHours(5);

        ActivityResponse response = activityService.create(55, createWithTimes(null, start, start.plusMinutes(30)));

        assertThat(response.durationMins()).isEqualTo(30);
    }

    private UpdateActivityRequest updateTimes(Integer durationMins, LocalDateTime start, LocalDateTime end) {
        return new UpdateActivityRequest(200, null, durationMins, null, null, null, null, null, null, start, end, null);
    }

    @Test
    void updateWithBothTimesRecomputesDurationAndDate() {
        Activity existing = ownedActivity();
        existing.setActivityDate(LocalDate.now());
        when(activityRepository.findByIdAndUserId(200, 55)).thenReturn(Optional.of(existing));
        stubSave();
        LocalDateTime start = LocalDate.now().minusDays(1).atTime(8, 0);

        ActivityResponse response = activityService.update(55, updateTimes(999, start, start.plusMinutes(75)));

        assertThat(existing.getDurationMins()).isEqualTo(75);
        assertThat(existing.getActivityDate()).isEqualTo(start.toLocalDate());
        assertThat(existing.getStartTime()).isEqualTo(start);
        assertThat(existing.getEndTime()).isEqualTo(start.plusMinutes(75));
        assertThat(response.startTime()).isEqualTo(start);
    }

    @Test
    void updateWithoutTimesLeavesStoredTimesUntouched() {
        Activity existing = ownedActivity();
        LocalDateTime start = LocalDate.now().minusDays(1).atTime(8, 0);
        existing.setStartTime(start);
        existing.setEndTime(start.plusMinutes(30));
        existing.setActivityDate(start.toLocalDate());
        when(activityRepository.findByIdAndUserId(200, 55)).thenReturn(Optional.of(existing));
        stubSave();

        activityService.update(55, updateTimes(null, null, null));

        assertThat(existing.getStartTime()).isEqualTo(start);
        assertThat(existing.getEndTime()).isEqualTo(start.plusMinutes(30));
        assertThat(existing.getActivityDate()).isEqualTo(start.toLocalDate());
        assertThat(existing.getDurationMins()).isEqualTo(30);
    }

    @Test
    void updateRejectsOnlyOneTime() {
        Activity existing = ownedActivity();
        when(activityRepository.findByIdAndUserId(200, 55)).thenReturn(Optional.of(existing));

        assertThatThrownBy(() -> activityService.update(55,
                updateTimes(null, null, LocalDateTime.now().minusHours(1))))
                .isInstanceOf(ValidationException.class)
                .hasMessageContaining("together");
        verify(activityRepository, never()).save(any());
    }

    @Test
    void updateAppliesTheSameSpanRuleAsCreate() {
        Activity existing = ownedActivity();
        when(activityRepository.findByIdAndUserId(200, 55)).thenReturn(Optional.of(existing));
        LocalDateTime start = LocalDateTime.now().minusDays(3);

        assertThatThrownBy(() -> activityService.update(55, updateTimes(null, start, start.plusHours(25))))
                .isInstanceOf(ValidationException.class);
        verify(activityRepository, never()).save(any());
    }

    // ---- listByDate ordering ----

    private Activity at(int id, LocalDateTime start, LocalDateTime createdAt) {
        Activity a = ownedActivity();
        a.setId(id);
        a.setStartTime(start);
        a.setEndTime(start == null ? null : start.plusMinutes(10));
        a.setCreatedAt(createdAt);
        return a;
    }

    @Test
    void listByDateOrdersByStartTimeFallingBackToCreationTimeForLegacyRows() {
        LocalDate day = LocalDate.of(2026, 12, 1);
        // Repository order (createdAt asc) differs from the expected chronology.
        Activity legacyAt8 = at(1, null, day.atTime(8, 0));
        Activity startAt930 = at(2, day.atTime(9, 30), day.atTime(9, 31));
        Activity legacyAt10 = at(3, null, day.atTime(10, 0));
        Activity startAt7LoggedAtNoon = at(4, day.atTime(7, 0), day.atTime(12, 0));
        when(activityRepository.findByUserIdAndActivityDateOrderByCreatedAtAsc(55, day))
                .thenReturn(List.of(legacyAt8, startAt930, legacyAt10, startAt7LoggedAtNoon));

        List<ActivityResponse> result = activityService.listByDate(55, "2026-12-01");

        assertThat(result).extracting(ActivityResponse::activityId).containsExactly(4, 1, 2, 3);
    }

    // ---- recent ----

    private Activity named(int id, String name, int typeId) {
        Activity a = new Activity();
        a.setId(id);
        a.setUserId(55);
        a.setName(name);
        a.setActivityType(type(typeId));
        a.setDurationMins(id);
        a.setPleasantness(3);
        a.setCostEuro(new BigDecimal("2.50"));
        a.setLocation("Home");
        a.setRecurrence("R");
        return a;
    }

    @Test
    void recentDeduplicatesByNameAndCategoryKeepingTheMostRecent() {
        when(activityRepository.findTop200ByUserIdAndNameIsNotNullOrderByCreatedAtDescIdDesc(55)).thenReturn(List.of(
                named(50, "Breakfast", 3),
                named(40, "  breakfast ", 3),   // same activity, older
                named(30, "Breakfast", 9),      // same name, other category: distinct
                named(20, "   ", 3),            // blank name: never a shortcut
                named(10, "Gym", 3)));

        List<RecentActivityResponse> recent = activityService.recent(55, null);

        assertThat(recent).extracting(RecentActivityResponse::name)
                .containsExactly("Breakfast", "Breakfast", "Gym");
        assertThat(recent.get(0).durationMins()).isEqualTo(50); // the most recent copy
        assertThat(recent.get(0).activityTypeId()).isEqualTo(3);
        assertThat(recent.get(0).activityTypeName()).isEqualTo("Work");
        assertThat(recent.get(0).costEuro()).isEqualTo("2.50");
        assertThat(recent.get(1).activityTypeId()).isEqualTo(9);
    }

    private List<Activity> distinctActivities(int count) {
        return java.util.stream.IntStream.rangeClosed(1, count)
                .mapToObj(i -> named(i, "Activity " + i, 3))
                .toList();
    }

    @Test
    void recentDefaultsToEightAndClampsTheLimit() {
        when(activityRepository.findTop200ByUserIdAndNameIsNotNullOrderByCreatedAtDescIdDesc(55))
                .thenReturn(distinctActivities(30));

        assertThat(activityService.recent(55, null)).hasSize(8);
        assertThat(activityService.recent(55, 0)).hasSize(1);
        assertThat(activityService.recent(55, -4)).hasSize(1);
        assertThat(activityService.recent(55, 5)).hasSize(5);
        assertThat(activityService.recent(55, 500)).hasSize(20);
    }

    @Test
    void recentIsEmptyForAUserWithNoNamedActivities() {
        when(activityRepository.findTop200ByUserIdAndNameIsNotNullOrderByCreatedAtDescIdDesc(55)).thenReturn(List.of());

        assertThat(activityService.recent(55, 8)).isEmpty();
    }
}
