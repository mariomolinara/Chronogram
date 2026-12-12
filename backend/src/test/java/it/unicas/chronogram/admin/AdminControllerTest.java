package it.unicas.chronogram.admin;

import com.fasterxml.jackson.databind.ObjectMapper;
import it.unicas.chronogram.admin.dto.AdminActivityFiltersResponse;
import it.unicas.chronogram.admin.dto.AdminActivityPageResponse;
import it.unicas.chronogram.admin.dto.AdminActivityResponse;
import it.unicas.chronogram.admin.dto.AdminStatsResponse;
import it.unicas.chronogram.admin.dto.AdminUserPageResponse;
import it.unicas.chronogram.admin.dto.AdminUserResponse;
import it.unicas.chronogram.common.GlobalExceptionHandler;
import it.unicas.chronogram.common.exception.ApiExceptions.ValidationException;
import it.unicas.chronogram.domain.AccountStatus;
import it.unicas.chronogram.domain.Role;
import it.unicas.chronogram.repository.ActivityFilter;
import it.unicas.chronogram.repository.UserAuthRepository;
import it.unicas.chronogram.security.AuthPrincipal;
import it.unicas.chronogram.security.JwtService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Slice test for the back-office endpoints: JSON envelope of the dashboard, the
 * download headers of the CSV exports, and that the administrator's id comes
 * from the authenticated principal rather than the request body. Role gating
 * itself lives in the security chain and is covered by SecurityConfigCorsTest.
 */
@WebMvcTest(controllers = AdminController.class)
@Import(GlobalExceptionHandler.class)
class AdminControllerTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;

    @MockBean private AdminService adminService;
    @MockBean private AdminUserService adminUserService;
    // Required by the auto-registered JwtAuthenticationFilter (a @Component).
    @MockBean private JwtService jwtService;
    @MockBean private UserAuthRepository userAuthRepository;

    private Authentication admin() {
        AuthPrincipal principal = new AuthPrincipal(1, "admin@example.com", Role.ADMIN);
        return new UsernamePasswordAuthenticationToken(principal, null, List.of());
    }

    @Test
    void statsAreReturnedInsideTheStandardEnvelope() throws Exception {
        when(adminService.stats()).thenReturn(new AdminStatsResponse(
                11, 4, 2, 340, 25, 10, 7,
                List.of(new AdminStatsResponse.DailyPoint(LocalDate.of(2026, 8, 1), 5))));

        mockMvc.perform(get("/api/admin/stats").with(authentication(admin())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.totalUsers").value(11))
                .andExpect(jsonPath("$.data.activeUsers").value(4))
                .andExpect(jsonPath("$.data.regularUsers").value(2))
                .andExpect(jsonPath("$.data.dailyActivities[0].day").value("2026-08-01"))
                .andExpect(jsonPath("$.data.dailyActivities[0].count").value(5));
    }

    @Test
    void activitiesExportIsServedAsADownloadableCsv() throws Exception {
        when(adminService.exportActivitiesCsv(ActivityFilter.none())).thenReturn("activity_id,user_id\r\n9,42\r\n");

        mockMvc.perform(get("/api/admin/export/activities.csv").with(authentication(admin())))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CONTENT_DISPOSITION,
                        "attachment; filename=\"chronogram-activities.csv\""))
                .andExpect(content().contentTypeCompatibleWith("text/csv"))
                // UTF-8 BOM first, so Excel on Windows does not mangle accents.
                .andExpect(result -> {
                    byte[] body = result.getResponse().getContentAsByteArray();
                    if (body.length < 3 || (body[0] & 0xFF) != 0xEF
                            || (body[1] & 0xFF) != 0xBB || (body[2] & 0xFF) != 0xBF) {
                        throw new AssertionError("CSV response is missing the UTF-8 BOM");
                    }
                });
    }

    @Test
    void usersExportIsServedAsADownloadableCsv() throws Exception {
        when(adminService.exportUsersCsv()).thenReturn("user_id,email\r\n42,ada@example.com\r\n");

        mockMvc.perform(get("/api/admin/export/users.csv").with(authentication(admin())))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CONTENT_DISPOSITION,
                        "attachment; filename=\"chronogram-users.csv\""));
    }

    @Test
    void credentialsUpdateUsesTheAuthenticatedAdministratorId() throws Exception {
        when(adminService.updateOwnCredentials(eq(1), any())).thenReturn(false);
        Map<String, Object> body = Map.of(
                "currentPassword", "initial-password",
                "newPassword", "brand-new-password");

        mockMvc.perform(post("/api/admin/account/credentials").with(authentication(admin())).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(body)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true));
    }

    @Test
    void credentialsUpdateRejectsAShortNewPassword() throws Exception {
        Map<String, Object> body = Map.of(
                "currentPassword", "initial-password",
                "newPassword", "short");

        mockMvc.perform(post("/api/admin/account/credentials").with(authentication(admin())).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(body)))
                .andExpect(status().isBadRequest());
    }

    // ---- participants ----

    private AdminUserResponse participant(AccountStatus status) {
        return new AdminUserResponse(7, "ada@example.com", "Ada", "Lovelace", status,
                LocalDateTime.of(2026, 8, 1, 9, 0), null, 12, LocalDate.of(2026, 8, 4));
    }

    @Test
    void theUserListBindsItsFiltersAndReturnsTheCounts() throws Exception {
        AdminUserPageResponse page = new AdminUserPageResponse(
                List.of(participant(AccountStatus.PENDING)), 0, 25, 1, 1,
                new AdminUserPageResponse.StatusCounts(3, 20, 1));
        when(adminUserService.list(eq(AccountStatus.PENDING), eq("ada"), eq(0), eq(25))).thenReturn(page);

        mockMvc.perform(get("/api/admin/users")
                        .param("status", "PENDING").param("query", "ada")
                        .param("page", "0").param("size", "25")
                        .with(authentication(admin())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.items[0].email").value("ada@example.com"))
                .andExpect(jsonPath("$.data.items[0].status").value("PENDING"))
                .andExpect(jsonPath("$.data.items[0].activityCount").value(12))
                .andExpect(jsonPath("$.data.counts.pending").value(3));
    }

    @Test
    void theUserListWorksWithNoFiltersAtAll() throws Exception {
        when(adminUserService.list(eq(null), eq(null), eq(null), eq(null)))
                .thenReturn(new AdminUserPageResponse(List.of(), 0, 25, 0, 0,
                        new AdminUserPageResponse.StatusCounts(0, 0, 0)));

        mockMvc.perform(get("/api/admin/users").with(authentication(admin())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items").isArray());
    }

    /** The acting administrator comes from the token, never from the payload. */
    @Test
    void approveUsesTheAuthenticatedAdministratorId() throws Exception {
        when(adminUserService.approve(eq(1), eq(7), eq("Welcome")))
                .thenReturn(participant(AccountStatus.ACTIVE));

        mockMvc.perform(post("/api/admin/users/7/approve").with(authentication(admin())).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("message", "Welcome"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.status").value("ACTIVE"));
    }

    /** The note is optional on the reversible actions, so no body must still work. */
    @Test
    void blockAcceptsAnAbsentBody() throws Exception {
        when(adminUserService.block(eq(1), eq(7), eq(null)))
                .thenReturn(participant(AccountStatus.BLOCKED));

        mockMvc.perform(post("/api/admin/users/7/block").with(authentication(admin())).with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("BLOCKED"));
    }

    /**
     * Deletion is irreversible, so the explanation sent to the user is mandatory
     * and the request is rejected before anything is removed.
     */
    @Test
    void deleteRequiresAMessageForTheUser() throws Exception {
        mockMvc.perform(post("/api/admin/users/7/delete").with(authentication(admin())).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("message", "   "))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false));

        verify(adminUserService, never()).delete(any(), any(), any());
    }

    @Test
    void deletePassesTheMessageThrough() throws Exception {
        mockMvc.perform(post("/api/admin/users/7/delete").with(authentication(admin())).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("message", "Withdrawn"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true));

        verify(adminUserService).delete(1, 7, "Withdrawn");
    }

    // ---- researcher data view ----

    private AdminActivityPageResponse onePage() {
        AdminActivityResponse item = new AdminActivityResponse(
                9, 42, LocalDate.of(2026, 8, 1),
                LocalDateTime.of(2026, 8, 1, 22, 30), LocalDateTime.of(2026, 8, 2, 0, 15), 105,
                8, "Sleep/Rest", "Sleep", "Long night", "R", 1, "Home", "0.00",
                LocalDateTime.of(2026, 8, 2, 7, 0),
                "Asia/Kolkata", "2026-08-02T05:00:00Z", LocalDateTime.of(2026, 8, 2, 10, 30));
        return new AdminActivityPageResponse(List.of(item), 0, 50, 1, 1,
                new AdminActivityPageResponse.Summary(1, 1, 105, "0.00", 1.0));
    }

    @Test
    void activitiesBindEveryFilterSortAndPagingParameter() throws Exception {
        ActivityFilter expected = new ActivityFilter(42, LocalDate.of(2026, 8, 1), LocalDate.of(2026, 8, 31),
                8, -1, 3, new BigDecimal("0.50"), new BigDecimal("20"), "sleep");
        when(adminService.listActivities(eq(expected), eq("pleasantness"), eq("asc"), eq(2), eq(25)))
                .thenReturn(onePage());

        mockMvc.perform(get("/api/admin/activities")
                        .param("userId", "42").param("from", "2026-08-01").param("to", "2026-08-31")
                        .param("activityTypeId", "8").param("pleasantnessMin", "-1").param("pleasantnessMax", "3")
                        .param("costMin", "0.50").param("costMax", "20").param("q", "sleep")
                        .param("sort", "pleasantness").param("dir", "asc").param("page", "2").param("size", "25")
                        .with(authentication(admin())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true));

        verify(adminService).listActivities(eq(expected), eq("pleasantness"), eq("asc"), eq(2), eq(25));
    }

    @Test
    void activitiesReturnTheDocumentedShapeWithoutAnyEmail() throws Exception {
        when(adminService.listActivities(eq(ActivityFilter.none()), eq(null), eq(null), eq(null), eq(null)))
                .thenReturn(onePage());

        mockMvc.perform(get("/api/admin/activities").with(authentication(admin())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items[0].activityId").value(9))
                .andExpect(jsonPath("$.data.items[0].userId").value(42))
                .andExpect(jsonPath("$.data.items[0].activityDate").value("2026-08-01"))
                .andExpect(jsonPath("$.data.items[0].startTime").value("2026-08-01T22:30:00"))
                .andExpect(jsonPath("$.data.items[0].endTime").value("2026-08-02T00:15:00"))
                .andExpect(jsonPath("$.data.items[0].durationMins").value(105))
                .andExpect(jsonPath("$.data.items[0].activityTypeId").value(8))
                .andExpect(jsonPath("$.data.items[0].activityTypeName").value("Sleep/Rest"))
                .andExpect(jsonPath("$.data.items[0].name").value("Sleep"))
                .andExpect(jsonPath("$.data.items[0].details").value("Long night"))
                .andExpect(jsonPath("$.data.items[0].recurrence").value("R"))
                .andExpect(jsonPath("$.data.items[0].pleasantness").value(1))
                .andExpect(jsonPath("$.data.items[0].location").value("Home"))
                .andExpect(jsonPath("$.data.items[0].costEuro").value("0.00"))
                .andExpect(jsonPath("$.data.items[0].createdAt").value("2026-08-02T07:00:00"))
                .andExpect(jsonPath("$.data.items[0].email").doesNotExist())
                .andExpect(jsonPath("$.data.page").value(0))
                .andExpect(jsonPath("$.data.size").value(50))
                .andExpect(jsonPath("$.data.totalItems").value(1))
                .andExpect(jsonPath("$.data.totalPages").value(1))
                .andExpect(jsonPath("$.data.summary.totalActivities").value(1))
                .andExpect(jsonPath("$.data.summary.participants").value(1))
                .andExpect(jsonPath("$.data.summary.totalMinutes").value(105))
                .andExpect(jsonPath("$.data.summary.totalCostEuro").value("0.00"))
                .andExpect(jsonPath("$.data.summary.averagePleasantness").value(1.0))
                .andExpect(result -> {
                    if (result.getResponse().getContentAsString().contains("@")) {
                        throw new AssertionError("The data view must never carry an email");
                    }
                });
    }

    @Test
    void activitiesRejectAMalformedDateWith400() throws Exception {
        mockMvc.perform(get("/api/admin/activities").param("from", "31-07-2026").with(authentication(admin())))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.message").value("Invalid value for parameter 'from'."));

        verify(adminService, never()).listActivities(any(), any(), any(), any(), any());
    }

    @Test
    void activitiesRejectANonNumericFilterWith400() throws Exception {
        mockMvc.perform(get("/api/admin/activities").param("costMin", "cheap").with(authentication(admin())))
                .andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/admin/activities").param("userId", "ada").with(authentication(admin())))
                .andExpect(status().isBadRequest());
    }

    @Test
    void activitiesMapServiceValidationErrorsTo400() throws Exception {
        when(adminService.listActivities(any(), eq("email"), any(), any(), any()))
                .thenThrow(new ValidationException("Invalid sort field 'email'."));

        mockMvc.perform(get("/api/admin/activities").param("sort", "email").with(authentication(admin())))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Invalid sort field 'email'."));
    }

    @Test
    void activityFiltersReturnParticipantsAndCategories() throws Exception {
        when(adminService.activityFilters()).thenReturn(new AdminActivityFiltersResponse(
                List.of(new AdminActivityFiltersResponse.Participant(7, 12)),
                List.of(new AdminActivityFiltersResponse.ActivityTypeOption(8, "Sleep/Rest"))));

        mockMvc.perform(get("/api/admin/activities/filters").with(authentication(admin())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.participants[0].userId").value(7))
                .andExpect(jsonPath("$.data.participants[0].activityCount").value(12))
                .andExpect(jsonPath("$.data.activityTypes[0].activityTypeId").value(8))
                .andExpect(jsonPath("$.data.activityTypes[0].name").value("Sleep/Rest"));
    }

    @Test
    void activitiesExportPassesTheFiltersThrough() throws Exception {
        ActivityFilter expected = new ActivityFilter(42, LocalDate.of(2026, 8, 1), null,
                null, null, null, null, null, "gym");
        when(adminService.exportActivitiesCsv(expected)).thenReturn("activity_id\r\n");

        mockMvc.perform(get("/api/admin/export/activities.csv")
                        .param("userId", "42").param("from", "2026-08-01").param("q", "gym")
                        // Sort and paging are not export parameters: ignored.
                        .param("sort", "userId").param("page", "3")
                        .with(authentication(admin())))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith("text/csv"));

        verify(adminService).exportActivitiesCsv(expected);
    }

    @Test
    void activitiesExportWithoutParametersExportsEverything() throws Exception {
        when(adminService.exportActivitiesCsv(ActivityFilter.none())).thenReturn("activity_id\r\n");

        mockMvc.perform(get("/api/admin/export/activities.csv").with(authentication(admin())))
                .andExpect(status().isOk());

        verify(adminService).exportActivitiesCsv(ActivityFilter.none());
    }
}
