package com.alcovia.tools.service;

import com.alcovia.tools.model.ApiModels.ToolDefinition;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;

@Component
public class ToolRegistry {

    private final List<ToolDefinition> definitions;

    public ToolRegistry() {
        this.definitions = List.of(
                new ToolDefinition(
                        "list_students",
                        "List students that the authenticated caller is authorized to view or act for (self for teen, linked child(ren) for parent, assigned student(s) for coach). Optional 'name' filters case-insensitively on trimmed student name.",
                        schema(
                                Map.of("name", prop("string", "Optional student name filter (case-insensitive substring or exact match).")),
                                List.of()
                        )
                ),
                new ToolDefinition(
                        "get_roadmap",
                        "Get a student's personal roadmap goals, milestones, statuses, and due dates. Returns 'forbidden' if caller is not authorized for student_id, or 'not_found' if no roadmap exists for that student.",
                        schema(
                                Map.of("student_id", prop("string", "Target student ID (e.g. ST001).")),
                                List.of("student_id")
                        )
                ),
                new ToolDefinition(
                        "list_sessions",
                        "List a student's mentoring/coaching sessions sorted earliest first. Optional 'status' may be 'upcoming' or 'past' (relative to current program time in meta.json) or omitted for all sessions. Internal coach notes are never exposed to teens or parents.",
                        schema(
                                Map.of(
                                        "student_id", prop("string", "Target student ID (e.g. ST001)."),
                                        "status", enumProp("string", List.of("upcoming", "past"), "Optional filter: 'upcoming' or 'past'. Omit for all.")
                                ),
                                List.of("student_id")
                        )
                ),
                new ToolDefinition(
                        "get_progress",
                        "Get dated progress log entries for a student sorted earliest first. Optional 'from' and 'to' dates (YYYY-MM-DD, inclusive) filter the date range.",
                        schema(
                                Map.of(
                                        "student_id", prop("string", "Target student ID (e.g. ST001)."),
                                        "from", prop("string", "Optional inclusive start date (YYYY-MM-DD)."),
                                        "to", prop("string", "Optional inclusive end date (YYYY-MM-DD).")
                                ),
                                List.of("student_id")
                        )
                ),
                new ToolDefinition(
                        "search_faqs",
                        "Search Alcovia program FAQs matching 'query'. Automatically excludes internal-only FAQs for non-coach callers and prefers the most recently updated FAQ when duplicate questions exist.",
                        schema(
                                Map.of("query", prop("string", "Search question or keywords about the Alcovia program.")),
                                List.of("query")
                        )
                ),
                new ToolDefinition(
                        "reschedule_session",
                        "Reschedule an authorized upcoming non-cancelled session to 'new_datetime' (ISO-8601). Enforces program policy: at least 12 hours notice before the session and no sessions scheduled during winter break (Dec 30 to Jan 3). Appends action to actions_log.jsonl.",
                        schema(
                                Map.of(
                                        "session_id", prop("string", "Session ID to reschedule (e.g. S005)."),
                                        "new_datetime", prop("string", "New start date-time in ISO-8601 format (e.g. 2026-12-28T17:30:00+05:30).")
                                ),
                                List.of("session_id", "new_datetime")
                        )
                ),
                new ToolDefinition(
                        "escalate_to_coach",
                        "Create an escalation task for the authorized student's assigned coach with a structured reason and summary. Appends action to actions_log.jsonl.",
                        schema(
                                Map.of(
                                        "student_id", prop("string", "Target student ID (e.g. ST009)."),
                                        "reason", prop("string", "Short reason code or category for escalation (e.g. mentor_change, fee_concern, schedule_conflict)."),
                                        "summary", prop("string", "Clear summary of context and requested action for the coach.")
                                ),
                                List.of("student_id", "reason", "summary")
                        )
                ),
                new ToolDefinition(
                        "log_feedback",
                        "Record feedback or a complaint for an authorized student. Appends action to actions_log.jsonl.",
                        schema(
                                Map.of(
                                        "student_id", prop("string", "Target student ID (e.g. ST010)."),
                                        "text", prop("string", "Feedback or complaint text to record.")
                                ),
                                List.of("student_id", "text")
                        )
                )
        );
    }

    public List<ToolDefinition> getDefinitions() {
        return definitions;
    }

    private static Map<String, Object> prop(String type, String description) {
        return Map.of("type", type, "description", description);
    }

    private static Map<String, Object> enumProp(String type, List<String> values, String description) {
        return Map.of("type", type, "enum", values, "description", description);
    }

    private static Map<String, Object> schema(Map<String, Object> properties, List<String> required) {
        return Map.of(
                "type", "object",
                "properties", properties,
                "required", required,
                "additionalProperties", false
        );
    }
}