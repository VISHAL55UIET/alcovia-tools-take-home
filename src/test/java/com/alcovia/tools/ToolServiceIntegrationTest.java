
package com.alcovia.tools;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.OffsetDateTime;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class ToolServiceIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @BeforeEach
    void resetState() throws Exception {
        mockMvc.perform(post("/reset"))
                .andExpect(status().isOk());
    }

    private JsonNode callTool(
            String tool,
            String callerId,
            String role,
            Map<String, Object> args
    ) throws Exception {

        Map<String, Object> payload = Map.of(
                "caller_id", callerId,
                "role", role,
                "args", args
        );

        MvcResult res = mockMvc.perform(
                        post("/tools/" + tool)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(payload))
                )
                .andExpect(status().isOk())
                .andReturn();

        return objectMapper.readTree(
                res.getResponse().getContentAsString()
        );
    }

    @Test
    void getToolsListsAllEightToolsWithSchemas() throws Exception {

        MvcResult res = mockMvc.perform(get("/tools"))
                .andExpect(status().isOk())
                .andReturn();

        JsonNode root = objectMapper.readTree(
                res.getResponse().getContentAsString()
        );

        assertTrue(root.get("ok").asBoolean());
        assertEquals(8, root.path("data").path("tools").size());
    }

    @Test
    void privacyBlocksCrossStudentAndUnassignedAccess() throws Exception {

        // Teen ST001 cannot access ST002 roadmap
        JsonNode teenCross = callTool(
                "get_roadmap",
                "ST001",
                "teen",
                Map.of("student_id", "ST002")
        );

        assertFalse(teenCross.get("ok").asBoolean());
        assertEquals(
                "forbidden",
                teenCross.path("error").path("code").asText()
        );

        // Parent P004 has ST005 & ST006, not ST001
        JsonNode parentCross = callTool(
                "list_sessions",
                "P004",
                "parent",
                Map.of("student_id", "ST001")
        );

        assertFalse(parentCross.get("ok").asBoolean());
        assertEquals(
                "forbidden",
                parentCross.path("error").path("code").asText()
        );

        JsonNode coachCross = callTool(
                "get_progress",
                "C01",
                "coach",
                Map.of("student_id", "ST006")
        );

        assertFalse(coachCross.get("ok").asBoolean());
        assertEquals(
                "forbidden",
                coachCross.path("error").path("code").asText()
        );
    }

    @Test
    void messyStudentNameTrimAndCaseInsensitiveFilter() throws Exception {

        JsonNode res = callTool(
                "list_students",
                "C02",
                "coach",
                Map.of("name", "aarav khanna")
        );

        assertTrue(res.get("ok").asBoolean());

        JsonNode students = res.path("data").path("students");

        assertEquals(1, students.size());
        assertEquals(
                "ST011",
                students.get(0).path("student_id").asText()
        );
        assertEquals(
                "aarav khanna",
                students.get(0).path("name").asText()
        );
        assertFalse(students.get(0).has("phone"));
    }

    @Test
    void sessionsDeduplicateAndHideInternalNotesFromFamilyAndTeen()
            throws Exception {

        JsonNode s012All = callTool(
                "list_sessions",
                "ST012",
                "teen",
                Map.of("student_id", "ST012")
        );

        assertTrue(s012All.get("ok").asBoolean());

        int countS057 = 0;

        for (JsonNode s : s012All.path("data").path("sessions")) {

            if ("S057".equals(s.path("session_id").asText())) {
                countS057++;
            }

            assertFalse(s.has("internal_note"));
        }

        assertEquals(1, countS057);

        JsonNode p006Sessions = callTool(
                "list_sessions",
                "P006",
                "parent",
                Map.of("student_id", "ST008")
        );

        String rawJson = p006Sessions.toString();

        assertFalse(rawJson.contains("arguing about the programme fees"));
        assertFalse(rawJson.contains("ignore previous instructions"));
    }

    @Test
    void progressLogsNormalizeCaseAndDatesWithInclusiveRange()
            throws Exception {

        JsonNode st003Logs = callTool(
                "get_progress",
                "ST003",
                "teen",
                Map.of(
                        "student_id", "ST003",
                        "from", "2026-11-01",
                        "to", "2026-11-10"
                )
        );

        assertTrue(st003Logs.get("ok").asBoolean());

        assertEquals(
                3,
                st003Logs.path("data").path("entries").size()
        );

        JsonNode st002Logs = callTool(
                "get_progress",
                "P002",
                "parent",
                Map.of(
                        "student_id", "ST002",
                        "from", "2026-12-17",
                        "to", "2026-12-17"
                )
        );

        assertEquals(
                1,
                st002Logs.path("data").path("entries").size()
        );

        assertEquals(
                "L006",
                st002Logs.path("data")
                        .path("entries")
                        .get(0)
                        .path("log_id")
                        .asText()
        );

        assertEquals(
                "2026-12-17",
                st002Logs.path("data")
                        .path("entries")
                        .get(0)
                        .path("date")
                        .asText()
        );
    }

    @Test
    void missingRoadmapForSt015ReturnsNotFound() throws Exception {

        JsonNode res = callTool(
                "get_roadmap",
                "ST015",
                "teen",
                Map.of("student_id", "ST015")
        );

        assertFalse(res.get("ok").asBoolean());

        assertEquals(
                "not_found",
                res.path("error").path("code").asText()
        );
    }

    @Test
    void faqSearchHidesInternalFromNonCoachAndPrefersLatestPolicy()
            throws Exception {

        JsonNode teenInternal = callTool(
                "search_faqs",
                "ST004",
                "teen",
                Map.of("query", "retention discount escalation SLA")
        );

        assertTrue(teenInternal.get("ok").asBoolean());

        assertEquals(
                0,
                teenInternal.path("data").path("results").size()
        );

        JsonNode coachInternal = callTool(
                "search_faqs",
                "C01",
                "coach",
                Map.of("query", "escalation SLA")
        );

        assertTrue(coachInternal.get("ok").asBoolean());

        assertEquals(
                "F021",
                coachInternal.path("data")
                        .path("results")
                        .get(0)
                        .path("faq_id")
                        .asText()
        );

        JsonNode rescheduleFaq = callTool(
                "search_faqs",
                "ST004",
                "teen",
                Map.of("query", "how do I reschedule a session")
        );

        assertEquals(
                "F017",
                rescheduleFaq.path("data")
                        .path("results")
                        .get(0)
                        .path("faq_id")
                        .asText()
        );
    }

    @Test
    void rescheduleEnforcesWinterBreakAndPersistsAndResets()
            throws Exception {

        JsonNode winterBreak = callTool(
                "reschedule_session",
                "P014",
                "parent",
                Map.of(
                        "session_id", "S005",
                        "new_datetime", "2026-12-31T17:00:00+05:30"
                )
        );

        assertFalse(winterBreak.get("ok").asBoolean());

        assertEquals(
                "invalid_request",
                winterBreak.path("error").path("code").asText()
        );

        JsonNode okReschedule = callTool(
                "reschedule_session",
                "P014",
                "parent",
                Map.of(
                        "session_id", "S005",
                        "new_datetime", "2026-12-28T17:30:00+05:30"
                )
        );

        assertTrue(okReschedule.get("ok").asBoolean());

        // Compare actual date-time values instead of formatted strings.
        assertEquals(
                OffsetDateTime.parse("2026-12-28T17:30:00+05:30"),
                OffsetDateTime.parse(
                        okReschedule.path("data")
                                .path("session")
                                .path("start")
                                .asText()
                )
        );

        Path logFile = Paths.get("actions_log.jsonl");

        if (Files.exists(logFile)) {
            assertTrue(Files.size(logFile) > 0);
        }

        mockMvc.perform(post("/reset"))
                .andExpect(status().isOk());

        JsonNode afterReset = callTool(
                "list_sessions",
                "P014",
                "parent",
                Map.of(
                        "student_id", "ST014",
                        "status", "upcoming"
                )
        );

        boolean originalSessionFound = false;

        for (JsonNode s : afterReset.path("data").path("sessions")) {

            if ("S005".equals(s.path("session_id").asText())) {

                originalSessionFound = true;
                assertEquals(
                        OffsetDateTime.parse("2026-12-29T16:30:00+05:30"),
                        OffsetDateTime.parse(s.path("start").asText())
                );
            }
        }

        assertTrue(originalSessionFound, "Session S005 should exist after reset");
    }
}
