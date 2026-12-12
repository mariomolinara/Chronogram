package it.unicas.chronogram.activity;

import com.fasterxml.jackson.databind.ObjectMapper;
import it.unicas.chronogram.activity.dto.ActivityResponse;
import it.unicas.chronogram.activity.dto.CreateActivityRequest;
import it.unicas.chronogram.activity.dto.RecentActivityResponse;
import it.unicas.chronogram.activity.dto.UpdateActivityRequest;
import it.unicas.chronogram.common.GlobalExceptionHandler;
import it.unicas.chronogram.common.exception.ApiExceptions.ResourceNotFoundException;
import it.unicas.chronogram.common.exception.ApiExceptions.ValidationException;
import it.unicas.chronogram.domain.Role;
import it.unicas.chronogram.repository.UserAuthRepository;
import it.unicas.chronogram.security.AuthPrincipal;
import it.unicas.chronogram.security.JwtService;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.test.web.servlet.MockMvc;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Slice test for the activity controller. The authenticated {@link AuthPrincipal}
 * is injected via spring-security-test's {@code authentication()} post-processor,
 * exercising the {@code @AuthenticationPrincipal} binding without a real JWT.
 */
@WebMvcTest(controllers = ActivityController.class)
@Import(GlobalExceptionHandler.class)
class ActivityControllerTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;

    @MockBean private ActivityService activityService;
    // Required by the auto-registered JwtAuthenticationFilter (a @Component).
    @MockBean private JwtService jwtService;
    @MockBean private UserAuthRepository userAuthRepository;

    private Authentication principal() {
        AuthPrincipal p = new AuthPrincipal(55, "ada@example.com", Role.USER);
        return new UsernamePasswordAuthenticationToken(p, null, List.of());
    }

    private ActivityResponse sampleResponse() {
        return new ActivityResponse(
                100, LocalDate.of(2026, 7, 31), 60, 2, "Office", "12.50",
                55, 3, null, null, "Work", "Working", true, false,
                "Team meeting", "Weekly sync", "R", null, null, null, null);
    }

    private String json(Object body) throws Exception {
        return objectMapper.writeValueAsString(body);
    }

    @Test
    void createUsesPrincipalUserId() throws Exception {
        when(activityService.create(eq(55), any())).thenReturn(sampleResponse());
        Map<String, Object> body = Map.of("activityTypeId", 3, "durationMins", 60, "pleasantness", 2);

        mockMvc.perform(post("/api/activities/create").with(authentication(principal())).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(json(body)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.activityId").value(100))
                .andExpect(jsonPath("$.data.activityTypeName").value("Work"));

        verify(activityService).create(eq(55), any());
    }

    /**
     * Regression for the lost-data bug: the form always sent these three keys,
     * the request record had no component for them and Jackson dropped them
     * without a word. This pins the JSON binding itself, not just the service.
     */
    @Test
    void createBindsNameDetailsAndRecurrenceFromTheFormPayload() throws Exception {
        when(activityService.create(eq(55), any())).thenReturn(sampleResponse());
        Map<String, Object> body = Map.of(
                "activityTypeId", 3, "durationMins", 60, "pleasantness", 2,
                "name", "Team meeting", "details", "Weekly sync", "recurrence", "R");

        mockMvc.perform(post("/api/activities/create").with(authentication(principal())).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(json(body)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.name").value("Team meeting"))
                .andExpect(jsonPath("$.data.details").value("Weekly sync"))
                .andExpect(jsonPath("$.data.recurrence").value("R"));

        ArgumentCaptor<CreateActivityRequest> captor = ArgumentCaptor.forClass(CreateActivityRequest.class);
        verify(activityService).create(eq(55), captor.capture());
        assertThat(captor.getValue().name()).isEqualTo("Team meeting");
        assertThat(captor.getValue().details()).isEqualTo("Weekly sync");
        assertThat(captor.getValue().recurrence()).isEqualTo("R");
    }

    @Test
    void createRejectsInvalidRecurrenceWith400() throws Exception {
        Map<String, Object> body = Map.of("activityTypeId", 3, "recurrence", "X");

        mockMvc.perform(post("/api/activities/create").with(authentication(principal())).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(json(body)))
                .andExpect(status().isBadRequest());
    }

    @Test
    void createRejectsMissingActivityTypeWith400() throws Exception {
        Map<String, Object> body = Map.of("durationMins", 60); // no activityTypeId

        mockMvc.perform(post("/api/activities/create").with(authentication(principal())).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(json(body)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false));
    }

    @Test
    void createRejectsOutOfRangePleasantnessWith400() throws Exception {
        Map<String, Object> body = Map.of("activityTypeId", 3, "pleasantness", 9);

        mockMvc.perform(post("/api/activities/create").with(authentication(principal())).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(json(body)))
                .andExpect(status().isBadRequest());
    }

    @Test
    void updateMapsNotFoundTo404() throws Exception {
        when(activityService.update(eq(55), any()))
                .thenThrow(new ResourceNotFoundException("Activity not found or access denied."));
        Map<String, Object> body = Map.of("activityId", 999, "durationMins", 30);

        mockMvc.perform(post("/api/activities/update").with(authentication(principal())).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(json(body)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.success").value(false));
    }

    @Test
    void deleteReturnsOk() throws Exception {
        Map<String, Object> body = Map.of("activityId", 100);

        mockMvc.perform(post("/api/activities/delete").with(authentication(principal())).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(json(body)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true));

        verify(activityService).delete(55, 100);
    }

    @Test
    void listReturnsActivitiesForPrincipal() throws Exception {
        when(activityService.listByDate(eq(55), any())).thenReturn(List.of(sampleResponse()));
        Map<String, Object> body = Map.of("activityDate", "2026-07-31");

        mockMvc.perform(post("/api/activities/list").with(authentication(principal())).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(json(body)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].activityId").value(100));
    }

    @Test
    void listMapsInvalidDateTo400() throws Exception {
        when(activityService.listByDate(eq(55), eq("31-07-2026")))
                .thenThrow(new ValidationException("Invalid date format. Expected format: YYYY-MM-DD."));
        Map<String, Object> body = Map.of("activityDate", "31-07-2026");

        mockMvc.perform(post("/api/activities/list").with(authentication(principal())).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(json(body)))
                .andExpect(status().isBadRequest());
    }

    @Test
    void protectedEndpointReturns401WithoutAuthentication() throws Exception {
        Map<String, Object> body = Map.of("activityTypeId", 3);

        mockMvc.perform(post("/api/activities/create").with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(json(body)))
                .andExpect(status().isUnauthorized());
    }

    // ---- start / end time ----

    private ActivityResponse timedResponse() {
        return new ActivityResponse(
                100, LocalDate.of(2026, 12, 3), 60, 2, "Office", "12.50",
                55, 3, LocalDateTime.of(2026, 12, 3, 11, 5, 0), null, "Work", "Working", true, false,
                "Team meeting", "Weekly sync", "R",
                LocalDateTime.of(2026, 12, 3, 10, 0), LocalDateTime.of(2026, 12, 3, 11, 0),
                "Asia/Kolkata", "2026-12-03T10:05:00Z");
    }

    @Test
    void createBindsStartAndEndTimeWithAndWithoutSeconds() throws Exception {
        when(activityService.create(eq(55), any())).thenReturn(timedResponse());
        Map<String, Object> body = Map.of(
                "activityTypeId", 3, "pleasantness", 2,
                "startTime", "2026-12-03T10:00:00",
                "endTime", "2026-12-03T11:00"); // no seconds: accepted too

        mockMvc.perform(post("/api/activities/create").with(authentication(principal())).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(json(body)))
                .andExpect(status().isOk())
                // Serialised as ISO strings, like createdAt - not as [y,m,d,h,m] arrays.
                .andExpect(jsonPath("$.data.startTime").value("2026-12-03T10:00:00"))
                .andExpect(jsonPath("$.data.endTime").value("2026-12-03T11:00:00"))
                .andExpect(jsonPath("$.data.createdAt").value("2026-12-03T11:05:00"))
                // The absolute instant and the device zone travel next to it.
                .andExpect(jsonPath("$.data.createdAtUtc").value("2026-12-03T10:05:00Z"))
                .andExpect(jsonPath("$.data.timeZone").value("Asia/Kolkata"));

        ArgumentCaptor<CreateActivityRequest> captor = ArgumentCaptor.forClass(CreateActivityRequest.class);
        verify(activityService).create(eq(55), captor.capture());
        assertThat(captor.getValue().startTime()).isEqualTo(LocalDateTime.of(2026, 12, 3, 10, 0));
        assertThat(captor.getValue().endTime()).isEqualTo(LocalDateTime.of(2026, 12, 3, 11, 0));
    }

    @Test
    void createWithoutTimesBindsThemAsNull() throws Exception {
        when(activityService.create(eq(55), any())).thenReturn(sampleResponse());
        Map<String, Object> body = Map.of("activityTypeId", 3, "durationMins", 60);

        mockMvc.perform(post("/api/activities/create").with(authentication(principal())).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(json(body)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.startTime").doesNotExist());

        ArgumentCaptor<CreateActivityRequest> captor = ArgumentCaptor.forClass(CreateActivityRequest.class);
        verify(activityService).create(eq(55), captor.capture());
        assertThat(captor.getValue().startTime()).isNull();
        assertThat(captor.getValue().endTime()).isNull();
    }

    @Test
    void createRejectsAMalformedStartTimeWith400() throws Exception {
        Map<String, Object> body = Map.of("activityTypeId", 3,
                "startTime", "03/12/2026 10:00", "endTime", "2026-12-03T11:00:00");

        mockMvc.perform(post("/api/activities/create").with(authentication(principal())).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(json(body)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false));

        verify(activityService, never()).create(any(), any());
    }

    @Test
    void createMapsATimeRuleViolationTo400() throws Exception {
        when(activityService.create(eq(55), any()))
                .thenThrow(new ValidationException("End time must be after start time."));
        Map<String, Object> body = Map.of("activityTypeId", 3,
                "startTime", "2026-12-03T11:00:00", "endTime", "2026-12-03T10:00:00");

        mockMvc.perform(post("/api/activities/create").with(authentication(principal())).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(json(body)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("End time must be after start time."));
    }

    @Test
    void updateBindsStartAndEndTime() throws Exception {
        when(activityService.update(eq(55), any())).thenReturn(timedResponse());
        Map<String, Object> body = Map.of("activityId", 100,
                "startTime", "2026-12-03T10:00:00", "endTime", "2026-12-03T11:00:00");

        mockMvc.perform(post("/api/activities/update").with(authentication(principal())).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(json(body)))
                .andExpect(status().isOk());

        ArgumentCaptor<UpdateActivityRequest> captor = ArgumentCaptor.forClass(UpdateActivityRequest.class);
        verify(activityService).update(eq(55), captor.capture());
        assertThat(captor.getValue().startTime()).isEqualTo(LocalDateTime.of(2026, 12, 3, 10, 0));
        assertThat(captor.getValue().endTime()).isEqualTo(LocalDateTime.of(2026, 12, 3, 11, 0));
    }

    // ---- recent ----

    @Test
    void recentReturnsTemplatesForThePrincipalWithoutPleasantnessOrTimes() throws Exception {
        when(activityService.recent(55, 5)).thenReturn(List.of(new RecentActivityResponse(
                "Breakfast", "At the bar", 3, "Meals", "R", "Home", 20, "2.50")));

        mockMvc.perform(get("/api/activities/recent").param("limit", "5").with(authentication(principal())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data[0].name").value("Breakfast"))
                .andExpect(jsonPath("$.data[0].details").value("At the bar"))
                .andExpect(jsonPath("$.data[0].activityTypeId").value(3))
                .andExpect(jsonPath("$.data[0].activityTypeName").value("Meals"))
                .andExpect(jsonPath("$.data[0].recurrence").value("R"))
                .andExpect(jsonPath("$.data[0].location").value("Home"))
                .andExpect(jsonPath("$.data[0].durationMins").value(20))
                .andExpect(jsonPath("$.data[0].costEuro").value("2.50"))
                .andExpect(jsonPath("$.data[0].pleasantness").doesNotExist())
                .andExpect(jsonPath("$.data[0].startTime").doesNotExist());
    }

    @Test
    void recentPassesANullLimitWhenAbsent() throws Exception {
        when(activityService.recent(55, null)).thenReturn(List.of());

        mockMvc.perform(get("/api/activities/recent").with(authentication(principal())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data").isArray());

        verify(activityService).recent(55, null);
    }

    @Test
    void recentRejectsANonNumericLimitWith400() throws Exception {
        mockMvc.perform(get("/api/activities/recent").param("limit", "many").with(authentication(principal())))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false));
    }

    @Test
    void recentRequiresAuthentication() throws Exception {
        mockMvc.perform(get("/api/activities/recent"))
                .andExpect(status().isUnauthorized());
    }

    private static org.springframework.test.web.servlet.request.RequestPostProcessor csrf() {
        return org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf();
    }
}
