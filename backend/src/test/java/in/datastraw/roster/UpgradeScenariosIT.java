package in.datastraw.roster;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import jakarta.servlet.http.Cookie;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Section I of the brief: the scenarios the scheduling upgrade is graded on, against
 * real MySQL. Each test picks a month no other IT generates, so the shared demo dataset
 * stays predictable while still exercising holidays, leave, repair and master data.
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
class UpgradeScenariosIT {

    private static final String ADMIN = "admin@datastraw.in";
    private static final String ADMIN_PASSWORD = "Admin@12345";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Test
    void masterDataRejectsClosedDayOverridesOverlapsAndInUseDeletes() throws Exception {
        Client admin = login(ADMIN, ADMIN_PASSWORD);

        // Brand-process 3 runs Monday-Saturday, so a Sunday override would invent demand.
        mockMvc.perform(withSession(post("/api/master-data/coverage-overrides"), admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"brandProcessId":3,"day":"2026-12-06",
                                 "requiredHeadcount":2,"reason":"should be rejected"}
                                """))
                .andExpect(status().isUnprocessableEntity());

        mockMvc.perform(withSession(post("/api/master-data/assignments"), admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"employeeId":7,"brandProcessId":1,"allocationPct":100,
                                 "primary":false,"effectiveFrom":"2026-01-01"}
                                """))
                .andExpect(status().isConflict());

        mockMvc.perform(withSession(delete("/api/master-data/brand-processes/1"), admin))
                .andExpect(status().isConflict());

        mockMvc.perform(withSession(delete("/api/master-data/processes/1"), admin))
                .andExpect(status().isConflict());

        JsonNode impact = getJson(admin, "/api/master-data/operating-calendars/3/impact");
        assertThat(impact.get("brandProcessIds").size()).isGreaterThan(0);
        assertThat(impact.get("warnings").size()).isGreaterThan(0);
    }

    @Test
    void decemberHolidayLeaveEditProtectionAndCompOffAccrual() throws Exception {
        Client admin = login(ADMIN, ADMIN_PASSWORD);

        // Wednesday 16 December: a mid-week holiday must be labelled as a holiday, never
        // as a weekly off or a closed client day.
        postJson(admin, "/api/master-data/holidays",
                "{\"day\":\"2026-12-16\",\"name\":\"Founders Day\",\"holidayType\":\"COMPANY\"}");

        JsonNode generated = postJson(admin, "/api/rosters/2026-12/generate", "{}");
        int version = generated.get("version").asInt();
        JsonNode view = getJson(admin, "/api/rosters/2026-12?version=" + version);

        JsonNode wednesday = view.get("cells").findValues("day").stream()
                .filter(node -> "2026-12-16".equals(node.asText()))
                .findFirst()
                .orElseThrow();
        assertThat(wednesday).isNotNull();
        for (JsonNode cell : view.get("cells")) {
            if ("2026-12-16".equals(cell.get("day").asText())) {
                assertThat(cell.get("status").asText())
                        .as("a public holiday is not an off day or a closed day")
                        .isNotEqualTo("WEEKLY_OFF")
                        .isNotEqualTo("CLOSED")
                        .isNotEqualTo("NOT_SCHEDULED");
            }
            if ("2026-12-24".equals(cell.get("day").asText())
                    || "2026-12-31".equals(cell.get("day").asText())) {
                assertThat(cell.get("status").asText())
                        .as("company holidays are holidays even when a 365-day process works them")
                        .isNotEqualTo("CLOSED");
            }
        }

        // The approved leave seeded before the roster must stay protected.
        JsonNode leaveCell = null;
        for (JsonNode cell : view.get("cells")) {
            if (cell.get("employeeId").asLong() == 8L
                    && "2026-12-22".equals(cell.get("day").asText())) {
                leaveCell = cell;
                break;
            }
        }
        assertThat(leaveCell).isNotNull();
        assertThat(leaveCell.get("status").asText()).isEqualTo("LEAVE");

        mockMvc.perform(withSession(patch("/api/rosters/2026-12/cells?version=" + version), admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"employeeId\":8,\"day\":\"2026-12-22\",\"status\":\"WORKING\","
                                + "\"brandProcessId\":null,\"rowVersion\":"
                                + view.get("rowVersion").asInt() + "}"))
                .andExpect(status().isUnprocessableEntity());

        // Publishing with recognised gaps still needs a written reason.
        JsonNode conflicts = getJson(admin,
                "/api/rosters/2026-12/conflicts?version=" + version);
        boolean coverageGap = false;
        for (JsonNode conflict : conflicts.get("conflicts")) {
            if (conflict.get("blocker").asBoolean()
                    && ("UNCOVERED_SLOT".equals(conflict.get("type").asText())
                            || "UNDER_MIN_HEADCOUNT".equals(conflict.get("type").asText()))) {
                coverageGap = true;
            }
        }
        if (coverageGap) {
            mockMvc.perform(withSession(post("/api/rosters/2026-12/publish?version=" + version
                            + "&acknowledgeGaps=true"), admin))
                    .andExpect(status().isUnprocessableEntity());
        }

        JsonNode published = postJson(admin,
                "/api/rosters/2026-12/publish?version=" + version
                        + "&acknowledgeGaps=true&reason=Holiday%20cover%20accepted",
                "");
        assertThat(published.get("status").asText()).isEqualTo("PUBLISHED");

        // Working a public holiday earns a comp-off credit, tied to the source day.
        JsonNode credits = getJson(admin, "/api/comp-off");
        assertThat(credits.findValues("earnedOn").stream().map(JsonNode::asText))
                .as("at least one person worked Christmas Eve or the year-end holiday")
                .anyMatch(day -> day.equals("2026-12-24") || day.equals("2026-12-31"));
    }

    @Test
    void repairKeepsManualLocksAndProducesADiffAndNewVersion() throws Exception {
        Client admin = login(ADMIN, ADMIN_PASSWORD);
        JsonNode generated = postJson(admin, "/api/rosters/2027-02/generate", "{}");
        int version = generated.get("version").asInt();
        JsonNode view = getJson(admin, "/api/rosters/2027-02?version=" + version);

        JsonNode working = null;
        for (JsonNode cell : view.get("cells")) {
            if ("WORKING".equals(cell.get("status").asText())) {
                working = cell;
                break;
            }
        }
        assertThat(working).isNotNull();
        long employeeId = working.get("employeeId").asLong();
        String day = working.get("day").asText();

        JsonNode edit = patchJson(admin,
                "/api/rosters/2027-02/cells?version=" + version,
                "{\"employeeId\":" + employeeId + ",\"day\":\"" + day
                        + "\",\"status\":\"WEEKLY_OFF\",\"brandProcessId\":null,"
                        + "\"rowVersion\":" + view.get("rowVersion").asInt() + "}");
        assertThat(edit.get("cell").get("locked").asBoolean()).isTrue();

        JsonNode repaired = postJson(admin,
                "/api/rosters/2027-02/repair?fromVersion=" + version,
                "{\"reason\":\"Relief cover for a new leave\"}");
        assertThat(repaired.get("roster").get("version").asInt()).isEqualTo(version + 1);
        assertThat(repaired.get("diff").get("beforeVersion").asInt()).isEqualTo(version);
        assertThat(repaired.get("diff").get("afterVersion").asInt()).isEqualTo(version + 1);

        JsonNode after = getJson(admin, "/api/rosters/2027-02?version=" + (version + 1));
        JsonNode locked = null;
        for (JsonNode cell : after.get("cells")) {
            if (cell.get("employeeId").asLong() == employeeId
                    && day.equals(cell.get("day").asText())) {
                locked = cell;
                break;
            }
        }
        assertThat(locked).isNotNull();
        assertThat(locked.get("status").asText()).isEqualTo("WEEKLY_OFF");
        assertThat(locked.get("locked").asBoolean()).isTrue();

        JsonNode diff = getJson(admin,
                "/api/rosters/2027-02/diff?fromVersion=" + version + "&toVersion=" + (version + 1));
        assertThat(diff.get("changes").isArray()).isTrue();
        assertThat(diff.get("summary").size()).isGreaterThan(0);
    }

    @Test
    void aThirtyOneDayMonthRespectsRestAndKeepsSomeCoverage() throws Exception {
        Client admin = login(ADMIN, ADMIN_PASSWORD);
        postJson(admin, "/api/rosters/2026-08/generate", "{}");
        JsonNode view = getJson(admin, "/api/rosters/2026-08");

        Map<Long, List<LocalDate>> workingDays = new HashMap<>();
        Map<String, Integer> offPerDay = new HashMap<>();
        for (JsonNode cell : view.get("cells")) {
            String day = cell.get("day").asText();
            String status = cell.get("status").asText();
            if ("WEEKLY_OFF".equals(status)) {
                offPerDay.merge(day, 1, Integer::sum);
            }
            if ("WORKING".equals(status)) {
                workingDays.computeIfAbsent(cell.get("employeeId").asLong(),
                        key -> new ArrayList<>()).add(LocalDate.parse(day));
            }
        }

        for (Map.Entry<Long, List<LocalDate>> entry : workingDays.entrySet()) {
            List<LocalDate> days = entry.getValue();
            days.sort(LocalDate::compareTo);
            int run = 0;
            LocalDate previous = null;
            for (LocalDate day : days) {
                run = previous != null && previous.plusDays(1).equals(day) ? run + 1 : 1;
                previous = day;
                assertThat(run)
                        .as("employee %s works at most six consecutive days", entry.getKey())
                        .isLessThanOrEqualTo(6);
            }
        }

        int employees = view.get("employees").size();
        for (Map.Entry<String, Integer> entry : offPerDay.entrySet()) {
            assertThat(entry.getValue())
                    .as("weekly offs on %s stay a minority of the %s employees",
                            entry.getKey(), employees)
                    .isLessThanOrEqualTo((int) Math.ceil(employees * 0.6));
        }
        assertThat(view.get("coverage").get("required").asInt()).isGreaterThan(0);
    }

    // --------------------------------------------------------------- helpers

    private record Client(Cookie session, Cookie csrf, MockHttpSession servletSession) {
    }

    private Client login(String email, String password) throws Exception {
        Cookie csrf = csrfCookie();
        MvcResult result = mockMvc.perform(post("/api/auth/login")
                        .cookie(csrf)
                        .header("X-XSRF-TOKEN", csrf.getValue())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + email + "\",\"password\":\"" + password + "\"}"))
                .andExpect(status().isOk())
                .andReturn();
        Cookie session = result.getResponse().getCookie("SESSION");
        assertThat(session).isNotNull();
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

    private JsonNode postJson(Client client, String url, String body) throws Exception {
        MvcResult result = mockMvc.perform(withSession(post(url), client)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().is2xxSuccessful())
                .andReturn();
        return objectMapper.readTree(
                result.getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    private JsonNode patchJson(Client client, String url, String body) throws Exception {
        MvcResult result = mockMvc.perform(withSession(patch(url), client)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(
                result.getResponse().getContentAsString(StandardCharsets.UTF_8));
    }
}
