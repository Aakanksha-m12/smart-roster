package in.datastraw.roster;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import in.datastraw.roster.domain.LeaveRequest;
import in.datastraw.roster.repository.LeaveRequestRepository;
import in.datastraw.roster.repository.RosterRepository;
import in.datastraw.roster.service.RosterPipelineService;
import jakarta.servlet.http.Cookie;
import java.nio.charset.StandardCharsets;
import java.time.YearMonth;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.context.TestPropertySource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Proves the security claims against the real application context and MySQL.
 *
 * The tests deliberately use the public HTTP surface, not the services directly, so a
 * missing @PreAuthorize or a forgotten scope filter fails here instead of in review.
 *
 * The application uses Spring Session JDBC, so the authenticated session lives in MySQL
 * and is addressed by the SESSION cookie. MockMvc does not follow cookies on its own, so
 * a logged-in client must replay both that cookie and the CSRF cookie on every request.
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
@AutoConfigureMockMvc
@TestPropertySource(properties = {
        "app.demo-users.enabled=true",
        "app.demo-users.admin-password=Admin@12345",
        "app.demo-users.lead-password=PodLead@12345",
        "app.demo-users.employee-password=Employee@12345"
})
class SecurityIT {

    private static final String APRIL = "2026-04";
    private static final YearMonth APRIL_MONTH = YearMonth.of(2026, 4);

    private static final String ADMIN = "admin@datastraw.in";
    private static final String SECOND_ADMIN = "admin2@datastraw.in";
    private static final String ADMIN_PASSWORD = "Admin@12345";
    private static final String ALPHA_LEAD = "alpha.lead@datastraw.in";
    private static final String POD_LEAD_PASSWORD = "PodLead@12345";
    private static final String EMPLOYEE = "employee@datastraw.in";
    private static final String EMPLOYEE_PASSWORD = "Employee@12345";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private RosterPipelineService pipeline;

    @Autowired
    private RosterRepository rosters;

    @Autowired
    private LeaveRequestRepository leaves;

    @BeforeEach
    void ensureAprilRoster() {
        if (rosters.findByRosterMonthOrderByVersionDesc(APRIL).isEmpty()) {
            pipeline.generateAndPersist(APRIL_MONTH, 20260401L);
        }
    }

    @Test
    void unauthenticatedApiRequestReturnsProblemJson() throws Exception {
        mockMvc.perform(get("/api/rosters/" + APRIL))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));
    }

    @Test
    void loginWithoutCsrfTokenIsRejected() throws Exception {
        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(loginBody(ADMIN, ADMIN_PASSWORD)))
                .andExpect(status().isForbidden());
    }

    @Test
    void adminSeesTheWholeAprilRoster() throws Exception {
        Client admin = login(ADMIN, ADMIN_PASSWORD);
        JsonNode view = getJson(admin, "/api/rosters/" + APRIL);

        assertThat(view.get("employees").size())
                .as("all 33 ACTIVE employees are rostered; the BENCH employee only joins "
                        + "when assigned this month")
                .isEqualTo(33);
        assertThat(view.get("days").size()).isEqualTo(30);
        assertThat(view.get("cells").size()).isEqualTo(33 * 30);
        assertThat(view.get("coverage").get("required").asInt()).isPositive();
    }

    @Test
    void employeeSeesOnlyTheirOwnRowAndNoCoverageReport() throws Exception {
        // Employees only see published rosters, so publish June before reading it.
        YearMonth june = YearMonth.of(2026, 6);
        pipeline.generateAndPersist(june, 20260601L);
        Client admin = login(ADMIN, ADMIN_PASSWORD);
        MvcResult publish = mockMvc.perform(withSession(
                        post("/api/rosters/2026-06/publish")
                                .param("version", "1")
                                .param("acknowledgeGaps", "true")
                                .param("reason", "June coverage shortfall accepted for the access test"), admin))
                .andReturn();
        assertThat(publish.getResponse().getStatus())
                .as(publish.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .isEqualTo(200);

        Client employee = login(EMPLOYEE, EMPLOYEE_PASSWORD);
        JsonNode view = getJson(employee, "/api/rosters/2026-06");

        assertThat(view.get("employees").size()).isEqualTo(1);
        assertThat(view.get("employees").get(0).get("id").asLong()).isEqualTo(7L);
        assertThat(view.get("cells").size()).isEqualTo(30);
        assertThat(view.get("coverage")).isNull();

        mockMvc.perform(withSession(get("/api/rosters/2026-06/coverage"), employee))
                .andExpect(status().isForbidden());
    }

    @Test
    void employeeCannotReadADraftRoster() throws Exception {
        pipeline.generateAndPersist(YearMonth.of(2026, 7), 20260701L);
        Client employee = login(EMPLOYEE, EMPLOYEE_PASSWORD);

        mockMvc.perform(withSession(get("/api/rosters/2026-07"), employee))
                .andExpect(status().isNotFound());
    }

    @Test
    void podLeadCannotEditAnotherPodsCell() throws Exception {
        Client alphaLead = login(ALPHA_LEAD, POD_LEAD_PASSWORD);
        JsonNode view = getJson(alphaLead, "/api/rosters/" + APRIL);
        int version = view.get("version").asInt();
        int rowVersion = view.get("rowVersion").asInt();

        // Employee 12 is in Beta's pod; Alpha's lead must not touch it.
        MvcResult result = patchCell(alphaLead, APRIL, version, 12L, "2026-04-01",
                "WEEKLY_OFF", null, rowVersion);

        assertThat(result.getResponse().getStatus()).isEqualTo(403);
    }

    @Test
    void adminEditBumpsRowVersionAndStaleWriteIsRejected() throws Exception {
        Client admin = login(ADMIN, ADMIN_PASSWORD);
        JsonNode view = getJson(admin, "/api/rosters/" + APRIL);
        int version = view.get("version").asInt();
        int rowVersion = view.get("rowVersion").asInt();
        JsonNode cell = view.get("cells").get(0);

        MvcResult first = patchCell(admin, APRIL, version,
                cell.get("employeeId").asLong(), cell.get("day").asText(),
                "WEEKLY_OFF", null, rowVersion);
        assertThat(first.getResponse().getStatus()).isEqualTo(200);

        MvcResult stale = patchCell(admin, APRIL, version,
                cell.get("employeeId").asLong(), cell.get("day").asText(),
                "WEEKLY_OFF", null, rowVersion);
        assertThat(stale.getResponse().getStatus()).isEqualTo(409);
    }

    @Test
    void publishWithoutAcknowledgingCoverageGapsIsRejected() throws Exception {
        Client admin = login(ADMIN, ADMIN_PASSWORD);
        JsonNode view = getJson(admin, "/api/rosters/" + APRIL);
        int version = view.get("version").asInt();
        int rowVersion = view.get("rowVersion").asInt();

        // Removing a working cell is the simplest deterministic way to create a gap.
        JsonNode cells = view.get("cells");
        for (int i = 0; i < cells.size(); i++) {
            JsonNode cell = cells.get(i);
            if (!"WORKING".equals(cell.get("status").asText())) {
                continue;
            }
            MvcResult edit = patchCell(admin, APRIL, version,
                    cell.get("employeeId").asLong(), cell.get("day").asText(),
                    "WEEKLY_OFF", null, rowVersion);
            assertThat(edit.getResponse().getStatus()).isEqualTo(200);
            rowVersion++;
            JsonNode conflicts = getJson(admin,
                    "/api/rosters/" + APRIL + "/conflicts?version=" + version);
            if (conflicts.get("summary").get("blockers").asInt() > 0) {
                break;
            }
        }

        MvcResult publish = mockMvc.perform(withSession(
                        post("/api/rosters/" + APRIL + "/publish")
                                .param("version", Integer.toString(version)), admin))
                .andReturn();
        assertThat(publish.getResponse().getStatus()).isEqualTo(422);
    }

    /**
     * Coverage demand in the seeded master data exceeds the people available, so a
     * generated month always has uncovered slots. An administrator may still publish it
     * by acknowledging that shortfall - the decision is audited - while a broken hard
     * rule stays unpublishable.
     */
    @Test
    void publishSucceedsOnceCoverageGapsAreAcknowledged() throws Exception {
        YearMonth may = YearMonth.of(2026, 5);
        pipeline.generateAndPersist(may, 20260501L);
        Client admin = login(ADMIN, ADMIN_PASSWORD);

        JsonNode conflicts = getJson(admin, "/api/rosters/2026-05/conflicts?version=1");
        assertThat(conflicts.get("summary").get("blockers").asInt())
                .as("the fixture must actually contain coverage blockers")
                .isPositive();

        MvcResult rejected = mockMvc.perform(withSession(
                        post("/api/rosters/2026-05/publish").param("version", "1"), admin))
                .andReturn();
        assertThat(rejected.getResponse().getStatus()).isEqualTo(422);

        MvcResult accepted = mockMvc.perform(withSession(
                        post("/api/rosters/2026-05/publish")
                                .param("version", "1")
                                .param("acknowledgeGaps", "true")
                                .param("reason", "May coverage shortfall accepted by the test"), admin))
                .andReturn();
        assertThat(accepted.getResponse().getStatus())
                .as(accepted.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .isEqualTo(200);
        JsonNode body = objectMapper.readTree(
                accepted.getResponse().getContentAsString(StandardCharsets.UTF_8));
        assertThat(body.get("status").asText()).isEqualTo("PUBLISHED");
    }

    @Test
    void malformedMonthIsRejectedBeforeItReachesSql() throws Exception {
        Client admin = login(ADMIN, ADMIN_PASSWORD);
        mockMvc.perform(withSession(get("/api/rosters/{month}", "2026-04' OR '1'='1"), admin))
                .andExpect(status().isBadRequest());
    }

    @Test
    void unknownJsonFieldIsRejected() throws Exception {
        Client admin = login(ADMIN, ADMIN_PASSWORD);
        mockMvc.perform(withSession(post("/api/rosters/" + APRIL + "/generate"), admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"seed\":1,\"role\":\"ADMIN\"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void repeatedFailedLoginsAreThrottled() throws Exception {
        String email = "nobody-" + UUID.randomUUID() + "@datastraw.in";
        Cookie csrf = csrfCookie();
        for (int i = 0; i < 5; i++) {
            mockMvc.perform(post("/api/auth/login")
                            .cookie(csrf)
                            .header("X-XSRF-TOKEN", csrf.getValue())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(loginBody(email, "Wrong@12345")))
                    .andExpect(status().isUnauthorized());
        }
        mockMvc.perform(post("/api/auth/login")
                        .cookie(csrf)
                        .header("X-XSRF-TOKEN", csrf.getValue())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(loginBody(email, "Wrong@12345")))
                .andExpect(status().isTooManyRequests());
    }

    @Test
    void podLeadCannotApproveAnotherPodsLeave() throws Exception {
        Client alphaLead = login(ALPHA_LEAD, POD_LEAD_PASSWORD);
        LeaveRequest pending = leaves.findAllByOrderByFromDateAscIdAsc().stream()
                .filter(leave -> "PENDING".equals(leave.getStatus()) && leave.getEmployeeId() == 13L)
                .findFirst()
                .orElseThrow();

        mockMvc.perform(withSession(patch("/api/leave/{id}", pending.getId()), alphaLead)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"APPROVED\"}"))
                .andExpect(status().isForbidden());
    }

    @Test
    void podLeadDiffHidesAnotherPodsChangesAndCoverage() throws Exception {
        YearMonth september = YearMonth.of(2026, 9);
        pipeline.generateAndPersist(september, 20260901L);
        pipeline.generateAndPersist(september, 20260902L);

        Client admin = login(ADMIN, ADMIN_PASSWORD);
        JsonNode betaView = getJson(admin, "/api/rosters/2026-09?version=2");
        int rowVersion = betaView.get("rowVersion").asInt();
        JsonNode betaCell = null;
        for (JsonNode cell : betaView.get("cells")) {
            if (cell.get("employeeId").asLong() == 12L
                    && "WORKING".equals(cell.get("status").asText())) {
                betaCell = cell;
                break;
            }
        }
        assertThat(betaCell).as("a working Beta cell to change").isNotNull();
        MvcResult edit = patchCell(admin, "2026-09", 2, 12L,
                betaCell.get("day").asText(), "WEEKLY_OFF", null, rowVersion);
        assertThat(edit.getResponse().getStatus()).isEqualTo(200);

        Client alphaLead = login(ALPHA_LEAD, POD_LEAD_PASSWORD);
        JsonNode scoped = getJson(alphaLead,
                "/api/rosters/2026-09/diff?fromVersion=1&toVersion=2");
        for (JsonNode change : scoped.get("changes")) {
            assertThat(change.get("employeeId").asLong())
                    .as("a pod lead must not see another pod's changed cell")
                    .isIn(1L, 7L, 8L, 9L, 10L, 11L);
        }

        JsonNode companyWide = getJson(admin,
                "/api/rosters/2026-09/diff?fromVersion=1&toVersion=2");
        boolean adminSeesTheChange = false;
        for (JsonNode change : companyWide.get("changes")) {
            if (change.get("employeeId").asLong() == 12L
                    && betaCell.get("day").asText().equals(change.get("day").asText())) {
                adminSeesTheChange = true;
            }
        }
        assertThat(adminSeesTheChange)
                .as("the Beta change exists and is visible to the company-wide role")
                .isTrue();
        assertThat(scoped.get("beforeCoverage").get("required").asInt())
                .as("coverage totals are rebuilt from the caller's visible rows")
                .isLessThan(companyWide.get("beforeCoverage").get("required").asInt());
    }

    @Test
    void onlyAnAdminCanManageAccounts() throws Exception {
        Client employee = login(EMPLOYEE, EMPLOYEE_PASSWORD);
        mockMvc.perform(withSession(get("/api/accounts"), employee))
                .andExpect(status().isForbidden());
        mockMvc.perform(withSession(post("/api/accounts"), employee)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"escalate@datastraw.in\","
                                + "\"displayName\":\"Escalate\",\"role\":\"ADMIN\"}"))
                .andExpect(status().isForbidden());

        Client alphaLead = login(ALPHA_LEAD, POD_LEAD_PASSWORD);
        mockMvc.perform(withSession(get("/api/accounts"), alphaLead))
                .andExpect(status().isForbidden());
    }

    @Test
    void adminProvisionsAnAccountThatMustChangeItsPassword() throws Exception {
        Client admin = login(ADMIN, ADMIN_PASSWORD);
        MvcResult created = mockMvc.perform(withSession(post("/api/accounts"), admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"zoya.login@datastraw.in\","
                                + "\"displayName\":\"Zoya Sheikh\",\"role\":\"EMPLOYEE\","
                                + "\"employeeId\":33}"))
                .andExpect(status().isCreated())
                .andReturn();
        JsonNode body = objectMapper.readTree(
                created.getResponse().getContentAsString(StandardCharsets.UTF_8));
        String temporaryPassword = body.get("temporaryPassword").asText();
        assertThat(temporaryPassword).as("a generated temporary password").isNotBlank();
        assertThat(body.get("account").get("mustChangePassword").asBoolean()).isTrue();

        // The temporary credential is usable only to reach the change-password endpoint.
        Client provisioned = login("zoya.login@datastraw.in", temporaryPassword);
        mockMvc.perform(withSession(get("/api/rosters/" + APRIL), provisioned))
                .andExpect(status().isForbidden());

        // One login per employee.
        mockMvc.perform(withSession(post("/api/accounts"), admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"zoya.second@datastraw.in\","
                                + "\"displayName\":\"Zoya Again\",\"role\":\"EMPLOYEE\","
                                + "\"employeeId\":33}"))
                .andExpect(status().isConflict());

        // An administrator cannot disable the account they are using.
        JsonNode accounts = getJson(admin, "/api/accounts");
        long adminId = 0;
        for (JsonNode account : accounts) {
            if (ADMIN.equals(account.get("email").asText())) {
                adminId = account.get("id").asLong();
            }
        }
        assertThat(adminId).isPositive();
        mockMvc.perform(withSession(patch("/api/accounts/" + adminId), admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"displayName\":\"Priya Admin\",\"role\":\"ADMIN\","
                                + "\"enabled\":false}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void employeeAvailabilityIsSelfServiceOnly() throws Exception {
        Client employee = login(EMPLOYEE, EMPLOYEE_PASSWORD);
        MvcResult own = mockMvc.perform(withSession(post("/api/availability"), employee)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"fromDate\":\"2027-02-10\",\"toDate\":\"2027-02-11\","
                                + "\"kind\":\"TRAINING\",\"note\":\"self-service test\"}"))
                .andExpect(status().isCreated())
                .andReturn();
        assertThat(objectMapper.readTree(
                        own.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .get("block").get("employeeId").asLong()).isEqualTo(7L);

        // Employee 8 is in the same pod but still outside an employee's own scope.
        mockMvc.perform(withSession(post("/api/availability"), employee)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"employeeId\":8,\"fromDate\":\"2027-02-12\","
                                + "\"toDate\":\"2027-02-12\",\"kind\":\"PERSONAL\"}"))
                .andExpect(status().isForbidden());

        JsonNode list = getJson(employee, "/api/availability?month=2027-02");
        assertThat(list.size()).isEqualTo(1);
        assertThat(list.get(0).get("employeeId").asLong()).isEqualTo(7L);
    }

    @Test
    void podLeadCanBlockOwnPodButNotAnotherPod() throws Exception {
        Client alphaLead = login(ALPHA_LEAD, POD_LEAD_PASSWORD);
        mockMvc.perform(withSession(post("/api/availability/preview"), alphaLead)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"employeeId\":8,\"fromDate\":\"2027-03-08\","
                                + "\"toDate\":\"2027-03-09\",\"kind\":\"MEETING\"}"))
                .andExpect(status().isOk());

        mockMvc.perform(withSession(post("/api/availability"), alphaLead)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"employeeId\":8,\"fromDate\":\"2027-03-08\","
                                + "\"toDate\":\"2027-03-09\",\"kind\":\"MEETING\"}"))
                .andExpect(status().isCreated());

        // Employee 13 is in Beta's pod.
        mockMvc.perform(withSession(post("/api/availability"), alphaLead)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"employeeId\":13,\"fromDate\":\"2027-03-10\","
                                + "\"toDate\":\"2027-03-10\",\"kind\":\"MEETING\"}"))
                .andExpect(status().isForbidden());
    }

    @Test
    void nobodyCanDecideTheirOwnLeaveButSecondAdminCan() throws Exception {
        Client alphaLead = login(ALPHA_LEAD, POD_LEAD_PASSWORD);

        // Employee 1 is the Alpha pod lead who is logged in here.
        String body = "{\"employeeId\":1,\"leaveType\":\"ANNUAL\","
                + "\"fromDate\":\"2026-09-14\",\"toDate\":\"2026-09-15\","
                + "\"reason\":\"self-approval regression\"}";
        MvcResult created = mockMvc.perform(withSession(post("/api/leave"), alphaLead)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isCreated())
                .andReturn();
        long leaveId = objectMapper.readTree(
                        created.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .get("id").asLong();

        mockMvc.perform(withSession(patch("/api/leave/" + leaveId), alphaLead)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"APPROVED\",\"note\":\"self\"}"))
                .andExpect(status().isForbidden())
                .andExpect(content().string(org.hamcrest.Matchers.containsString(
                        "cannot decide your own leave")));

        Client secondAdmin = login(SECOND_ADMIN, ADMIN_PASSWORD);
        MvcResult decided = mockMvc.perform(withSession(
                        patch("/api/leave/" + leaveId), secondAdmin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"APPROVED\",\"note\":\"approved by second admin\"}"))
                .andExpect(status().isOk())
                .andReturn();
        assertThat(objectMapper.readTree(
                        decided.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .get("leave").get("status").asText()).isEqualTo("APPROVED");
    }

    /**
     * The state a browser keeps between requests: the session cookie plus the CSRF cookie.
     * A servlet session is carried too, so the helper also works if Spring Session is
     * switched off for a deployment.
     */
    private record Client(Cookie session, Cookie csrf, MockHttpSession servletSession) {
    }

    private Client login(String email, String password) throws Exception {
        Cookie csrf = csrfCookie();
        MvcResult result = mockMvc.perform(post("/api/auth/login")
                        .cookie(csrf)
                        .header("X-XSRF-TOKEN", csrf.getValue())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(loginBody(email, password)))
                .andExpect(status().isOk())
                .andReturn();

        Cookie session = result.getResponse().getCookie("SESSION");
        assertThat(session).as("Spring Session cookie issued at login").isNotNull();
        MockHttpSession servletSession =
                (MockHttpSession) result.getRequest().getSession(false);
        return new Client(session, csrf, servletSession);
    }

    private static MockHttpServletRequestBuilder withSession(
            MockHttpServletRequestBuilder builder, Client client) {
        builder.cookie(client.session()).cookie(client.csrf());
        builder.header("X-XSRF-TOKEN", client.csrf().getValue());
        if (client.servletSession() != null) {
            builder.session(client.servletSession());
        }
        return builder;
    }

    private Cookie csrfCookie() throws Exception {
        MvcResult result = mockMvc.perform(get("/api/auth/me"))
                .andExpect(status().isOk())
                .andReturn();
        Cookie cookie = result.getResponse().getCookie("XSRF-TOKEN");
        assertThat(cookie).isNotNull();
        return cookie;
    }

    private JsonNode getJson(Client client, String url) throws Exception {
        MvcResult result = mockMvc.perform(withSession(get(url), client))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(
                result.getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    private MvcResult patchCell(Client client, String month, int version,
            long employeeId, String day, String status, Long brandProcessId, int rowVersion)
            throws Exception {
        String body = "{\"employeeId\":" + employeeId
                + ",\"day\":\"" + day + "\""
                + ",\"status\":\"" + status + "\""
                + ",\"brandProcessId\":" + (brandProcessId == null ? "null" : brandProcessId)
                + ",\"rowVersion\":" + rowVersion + "}";
        return mockMvc.perform(withSession(
                        patch("/api/rosters/" + month + "/cells")
                                .param("version", Integer.toString(version)), client)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andReturn();
    }

    private static String loginBody(String email, String password) {
        return "{\"email\":\"" + email + "\",\"password\":\"" + password + "\"}";
    }
}
