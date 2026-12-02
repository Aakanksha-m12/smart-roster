package in.datastraw.roster;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import in.datastraw.roster.repository.RosterRepository;
import in.datastraw.roster.service.RosterPipelineService;
import jakarta.servlet.http.Cookie;
import java.nio.charset.StandardCharsets;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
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
 * Exercises the batch-16 write paths against real MySQL: master-data authorisation,
 * leave request creation and preview, off swaps and comp-off.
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
class MasterDataAndLeaveIT {

    private static final String OCTOBER = "2026-10";
    private static final YearMonth OCTOBER_MONTH = YearMonth.of(2026, 10);

    private static final String ADMIN = "admin@datastraw.in";
    private static final String ADMIN_PASSWORD = "Admin@12345";
    private static final String EMPLOYEE = "employee@datastraw.in";
    private static final String EMPLOYEE_PASSWORD = "Employee@12345";
    private static final long DEMO_EMPLOYEE_ID = 7L;

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private RosterPipelineService pipeline;

    @Autowired
    private RosterRepository rosters;

    @BeforeEach
    void ensureOctoberRoster() {
        if (rosters.findByRosterMonthOrderByVersionDesc(OCTOBER).isEmpty()) {
            pipeline.generateAndPersist(OCTOBER_MONTH, 20261001L);
        }
    }

    @Test
    void employeeCannotWriteMasterData() throws Exception {
        Client employee = login(EMPLOYEE, EMPLOYEE_PASSWORD);
        mockMvc.perform(withSession(post("/api/master-data/pods"), employee)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Unauthorised Pod\"}"))
                .andExpect(status().isForbidden());
    }

    @Test
    void adminCreatesAPodAndAHolidayAndDuplicateHolidayIsRejected() throws Exception {
        Client admin = login(ADMIN, ADMIN_PASSWORD);
        String podName = "Pod " + UUID.randomUUID().toString().substring(0, 8);

        JsonNode afterPod = postJson(admin, "/api/master-data/pods",
                "{\"name\":\"" + podName + "\",\"description\":\"created by a test\"}");
        assertThat(names(afterPod.get("pods"), "name")).contains(podName);

        String day = "2027-12-24";
        JsonNode afterHoliday = postJson(admin, "/api/master-data/holidays",
                "{\"day\":\"" + day + "\",\"name\":\"Test Holiday\",\"holidayType\":\"COMPANY\"}");
        assertThat(days(afterHoliday.get("holidays"))).contains(day);

        mockMvc.perform(withSession(post("/api/master-data/holidays"), admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"day\":\"" + day + "\",\"name\":\"Duplicate\"}"))
                .andExpect(status().isConflict());
    }

    @Test
    void employeeRequestsOwnLeaveAndSeesImpactPreview() throws Exception {
        Client employee = login(EMPLOYEE, EMPLOYEE_PASSWORD);

        String previewBody = """
                {"employeeId":7,"leaveType":"ANNUAL","fromDate":"2026-10-05",
                 "toDate":"2026-10-07","reason":"family"}
                """;
        JsonNode preview = postJson(employee, "/api/leave/preview", previewBody);
        assertThat(preview.get("months").toString()).contains("2026-10");
        assertThat(preview.get("calendarDays").asInt()).isEqualTo(3);

        JsonNode created = postJson(employee, "/api/leave", previewBody);
        assertThat(created.get("status").asText()).isEqualTo("PENDING");
        assertThat(created.get("employeeId").asLong()).isEqualTo(DEMO_EMPLOYEE_ID);

        mockMvc.perform(withSession(post("/api/leave"), employee)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"employeeId":8,"leaveType":"ANNUAL","fromDate":"2026-10-12",
                                 "toDate":"2026-10-13"}
                                """))
                .andExpect(status().isForbidden());
    }

    @Test
    void offSwapMovesAWeeklyOffToAWorkingDay() throws Exception {
        Client admin = login(ADMIN, ADMIN_PASSWORD);
        JsonNode view = getJson(admin, "/api/rosters/" + OCTOBER);
        int version = view.get("version").asInt();

        Map<Long, List<String>> offs = new HashMap<>();
        Map<Long, List<String>> workings = new HashMap<>();
        for (JsonNode cell : view.get("cells")) {
            long employeeId = cell.get("employeeId").asLong();
            String day = cell.get("day").asText();
            if ("WEEKLY_OFF".equals(cell.get("status").asText())) {
                offs.computeIfAbsent(employeeId, key -> new ArrayList<>()).add(day);
            } else if ("WORKING".equals(cell.get("status").asText())) {
                workings.computeIfAbsent(employeeId, key -> new ArrayList<>()).add(day);
            }
        }

        JsonNode feasiblePreview = null;
        long employeeId = 0;
        String fromDay = null;
        String toDay = null;
        outer:
        for (Map.Entry<Long, List<String>> entry : offs.entrySet()) {
            List<String> workingDays = workings.get(entry.getKey());
            if (workingDays == null) {
                continue;
            }
            for (String off : entry.getValue()) {
                // A handful of candidates per person keeps the search quick while still
                // covering the common case: move the off onto a nearby working day.
                for (String working : workingDays.subList(0, Math.min(5, workingDays.size()))) {
                    String body = "{\"employeeId\":" + entry.getKey()
                            + ",\"fromDay\":\"" + off + "\""
                            + ",\"toDay\":\"" + working + "\"}";
                    JsonNode preview = postJson(admin,
                            "/api/rosters/" + OCTOBER + "/off-swap/preview?version=" + version, body);
                    if (preview.get("feasible").asBoolean()) {
                        feasiblePreview = preview;
                        employeeId = entry.getKey();
                        fromDay = off;
                        toDay = working;
                        break outer;
                    }
                }
            }
        }

        assertThat(feasiblePreview)
                .as("the generated October roster should contain at least one feasible off swap")
                .isNotNull();

        int rowVersion = view.get("rowVersion").asInt();
        JsonNode result = postJson(admin,
                "/api/rosters/" + OCTOBER + "/off-swap?version=" + version,
                "{\"employeeId\":" + employeeId
                        + ",\"fromDay\":\"" + fromDay + "\""
                        + ",\"toDay\":\"" + toDay + "\""
                        + ",\"rowVersion\":" + rowVersion + "}");

        assertThat(result.get("cells").get(0).get("status").asText()).isEqualTo("WORKING");
        assertThat(result.get("cells").get(1).get("status").asText()).isEqualTo("WEEKLY_OFF");
    }

    @Test
    void compOffConsumesAGrantedCredit() throws Exception {
        Client admin = login(ADMIN, ADMIN_PASSWORD);

        JsonNode credit = postJson(admin, "/api/comp-off/credits",
                "{\"employeeId\":" + DEMO_EMPLOYEE_ID
                        + ",\"earnedOn\":\"2026-09-15\",\"note\":\"worked a festival\"}");
        assertThat(credit.get("status").asText()).isEqualTo("EARNED");

        JsonNode view = getJson(admin, "/api/rosters/" + OCTOBER);
        int version = view.get("version").asInt();
        int rowVersion = view.get("rowVersion").asInt();
        String workingDay = null;
        for (JsonNode cell : view.get("cells")) {
            if (cell.get("employeeId").asLong() == DEMO_EMPLOYEE_ID
                    && "WORKING".equals(cell.get("status").asText())) {
                workingDay = cell.get("day").asText();
                break;
            }
        }
        assertThat(workingDay).isNotNull();

        JsonNode result = postJson(admin,
                "/api/rosters/" + OCTOBER + "/comp-off?version=" + version,
                "{\"employeeId\":" + DEMO_EMPLOYEE_ID
                        + ",\"day\":\"" + workingDay + "\""
                        + ",\"rowVersion\":" + rowVersion + "}");
        assertThat(result.get("cell").get("status").asText()).isEqualTo("COMP_OFF");

        JsonNode summary = getJson(admin, "/api/comp-off/" + DEMO_EMPLOYEE_ID);
        assertThat(summary.get("available").asInt()).isZero();
    }

    @Test
    void employeeCannotReadAnotherEmployeesCompOffBalance() throws Exception {
        Client employee = login(EMPLOYEE, EMPLOYEE_PASSWORD);
        mockMvc.perform(withSession(get("/api/comp-off/8"), employee))
                .andExpect(status().isForbidden());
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

    private static List<String> names(JsonNode array, String field) {
        List<String> values = new ArrayList<>();
        for (JsonNode node : array) {
            values.add(node.get(field).asText());
        }
        return values;
    }

    private static List<String> days(JsonNode array) {
        List<String> values = new ArrayList<>();
        for (JsonNode node : array) {
            values.add(node.get("day").asText());
        }
        return values;
    }
}
