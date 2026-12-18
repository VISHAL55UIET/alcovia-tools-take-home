
package com.alcovia.tools.service;

import com.alcovia.tools.exception.ToolException;
import com.alcovia.tools.model.ApiModels.ToolRequest;
import com.alcovia.tools.model.DomainModels.*;
import com.alcovia.tools.security.AuthorizationService;
import com.alcovia.tools.store.DataStore;

import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.LocalDate;
import java.time.MonthDay;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

@Service
public class ToolService {

    private static final long MIN_RESCHEDULE_NOTICE_HOURS = 12L;

    private static final Set<String> STOP_WORDS = Set.of(
            "a", "an", "the", "is", "are", "was", "were", "do", "does", "did",
            "i", "my", "me", "we", "our", "you", "your", "for", "of", "in",
            "on", "to"
    );

    private final DataStore store;
    private final AuthorizationService auth;

    public ToolService(DataStore store, AuthorizationService auth) {
        this.store = store;
        this.auth = auth;
    }

    public Object execute(String toolName, ToolRequest request) {

        if (request == null) {
            throw ToolException.invalidRequest("Request body must not be null.");
        }

        String role = auth.normalizeAndValidateRole(request.role());
        String callerId = auth.normalizeAndValidateCallerId(request.caller_id());

        Map<String, Object> args = request.args() == null
                ? Map.of()
                : request.args();

        String normalizedTool = toolName == null
                ? ""
                : toolName.trim().toLowerCase(Locale.ROOT);

        return switch (normalizedTool) {
            case "list_students" -> listStudents(callerId, role, args);
            case "get_roadmap" -> getRoadmap(callerId, role, args);
            case "list_sessions" -> listSessions(callerId, role, args);
            case "get_progress" -> getProgress(callerId, role, args);
            case "search_faqs" -> searchFaqs(callerId, role, args);
            case "reschedule_session" -> rescheduleSession(callerId, role, args);
            case "escalate_to_coach" -> escalateToCoach(callerId, role, args);
            case "log_feedback" -> logFeedback(callerId, role, args);
            default -> throw ToolException.notFound("Unknown tool: " + toolName);
        };
    }

    // --------------------------------------------------
    // 1. LIST STUDENTS
    // --------------------------------------------------

    private Map<String, Object> listStudents(
            String callerId,
            String role,
            Map<String, Object> args
    ) {

        List<StudentRecord> allowed = auth.authorizedStudents(callerId, role);

        String nameFilter = optionalString(args, "name");

        List<StudentSummary> matches = allowed.stream()
                .filter(s -> {

                    if (nameFilter == null || nameFilter.isBlank()) {
                        return true;
                    }

                    String target = s.name().trim().toLowerCase(Locale.ROOT);
                    String filter = nameFilter.trim().toLowerCase(Locale.ROOT);

                    return target.equals(filter) || target.contains(filter);
                })
                .map(StudentRecord::toSummary)
                .toList();

        return Map.of("students", matches);
    }

    // --------------------------------------------------
    // 2. GET ROADMAP
    // --------------------------------------------------

    private RoadmapRecord getRoadmap(
            String callerId,
            String role,
            Map<String, Object> args
    ) {

        String studentId = requiredString(args, "student_id");

        StudentRecord student = auth.requireAuthorizedStudent(
                callerId,
                role,
                studentId
        );

        RoadmapRecord roadmap = store.findRoadmap(student.student_id());

        if (roadmap == null) {
            throw ToolException.notFound(
                    "No roadmap found for student " + student.student_id()
            );
        }

        return roadmap;
    }

    // --------------------------------------------------
    // 3. LIST SESSIONS
    // --------------------------------------------------

    private Map<String, Object> listSessions(
            String callerId,
            String role,
            Map<String, Object> args
    ) {

        String studentId = requiredString(args, "student_id");

        StudentRecord student = auth.requireAuthorizedStudent(
                callerId,
                role,
                studentId
        );

        String statusFilter = optionalString(args, "status");

        OffsetDateTime now = store.getNow();

        List<SessionRecord> studentSessions =
                store.sessionsForStudent(student.student_id());

        List<SessionRecord> filtered = new ArrayList<>();

        if (statusFilter != null && !statusFilter.isBlank()) {

            String normStatus = statusFilter.trim().toLowerCase(Locale.ROOT);

            if (!normStatus.equals("upcoming") && !normStatus.equals("past")) {
                throw ToolException.invalidRequest(
                        "Invalid 'status' filter: " + statusFilter
                                + ". Expected 'upcoming', 'past', or omitted."
                );
            }

            for (SessionRecord s : studentSessions) {

                OffsetDateTime start = store.parseDateTime(s.start());

                boolean isUpcoming = start.toInstant().isAfter(now.toInstant());

                if ("upcoming".equals(normStatus) && isUpcoming) {
                    filtered.add(s);
                } else if ("past".equals(normStatus) && !isUpcoming) {
                    filtered.add(s);
                }
            }

        } else {
            filtered.addAll(studentSessions);
        }

        if ("coach".equals(role)) {

            List<CoachSessionView> views = filtered.stream()
                    .map(SessionRecord::toCoachView)
                    .toList();

            return Map.of("sessions", views);

        } else {

            List<SessionView> views = filtered.stream()
                    .map(SessionRecord::toFamilyOrTeenView)
                    .toList();

            return Map.of("sessions", views);
        }
    }

    // --------------------------------------------------
    // 4. GET PROGRESS
    // --------------------------------------------------

    private Map<String, Object> getProgress(
            String callerId,
            String role,
            Map<String, Object> args
    ) {

        String studentId = requiredString(args, "student_id");

        StudentRecord student = auth.requireAuthorizedStudent(
                callerId,
                role,
                studentId
        );

        String fromRaw = optionalString(args, "from");
        String toRaw = optionalString(args, "to");

        LocalDate fromDate = (fromRaw == null || fromRaw.isBlank())
                ? null
                : store.parseDate(fromRaw);

        LocalDate toDate = (toRaw == null || toRaw.isBlank())
                ? null
                : store.parseDate(toRaw);

        if (fromDate != null && toDate != null
                && fromDate.isAfter(toDate)) {

            throw ToolException.invalidRequest(
                    "'from' date (" + fromDate
                            + ") must not be after 'to' date (" + toDate + ")."
            );
        }

        List<ProgressEntryView> entries =
                store.logsForStudent(student.student_id()).stream()

                        .filter(log -> {

                            LocalDate logDate = LocalDate.parse(log.date());

                            if (fromDate != null && logDate.isBefore(fromDate)) {
                                return false;
                            }

                            if (toDate != null && logDate.isAfter(toDate)) {
                                return false;
                            }

                            return true;
                        })

                        .map(log -> new ProgressEntryView(
                                log.log_id(),
                                log.student_id(),
                                log.date(),
                                log.text()
                        ))
                        .toList();

        return Map.of("entries", entries);
    }

    // --------------------------------------------------
    // 5. SEARCH FAQS
    // --------------------------------------------------

    private Map<String, Object> searchFaqs(
            String callerId,
            String role,
            Map<String, Object> args
    ) {

        // Validate caller identity first
        auth.authorizedStudentIds(callerId, role);

        String query = requiredString(args, "query");

        String normQuery = query.trim().toLowerCase(Locale.ROOT);

        List<String> queryTokens = tokenize(normQuery);

        // Role visibility:
        // Internal FAQs are only visible to coaches.
        List<FaqRecord> visibleFaqs = store.allFaqs().stream()

                .filter(f -> {

                    String audience = f.audience() == null
                            ? "all"
                            : f.audience().trim().toLowerCase(Locale.ROOT);

                    if ("internal".equals(audience) && !"coach".equals(role)) {
                        return false;
                    }

                    return true;
                })
                .toList();

        // Deduplicate by normalized question.
        // Keep the newest updated_at entry.
        Map<String, FaqRecord> latestByQuestion = new LinkedHashMap<>();

        for (FaqRecord faq : visibleFaqs) {

            String qKey = normalizeQuestion(faq.question());

            FaqRecord existing = latestByQuestion.get(qKey);

            if (existing == null ||
                    compareUpdatedAt(
                            faq.updated_at(),
                            existing.updated_at()
                    ) > 0) {

                latestByQuestion.put(qKey, faq);
            }
        }

        // Score matching FAQs
        List<ScoredFaq> scored = new ArrayList<>();

        for (FaqRecord faq : latestByQuestion.values()) {

            int score = scoreFaq(
                    faq,
                    normQuery,
                    queryTokens
            );

            if (score > 0) {
                scored.add(new ScoredFaq(faq, score));
            }
        }

        // Sort by relevance and latest update date
        scored.sort((a, b) -> {

            int byScore = Integer.compare(b.score(), a.score());

            if (byScore != 0) {
                return byScore;
            }

            return Integer.compare(
                    0,
                    compareUpdatedAt(
                            a.faq().updated_at(),
                            b.faq().updated_at()
                    )
            );
        });

        List<FaqView> results = scored.stream()
                .map(s -> new FaqView(
                        s.faq().faq_id(),
                        s.faq().question(),
                        s.faq().answer(),
                        s.faq().updated_at()
                ))
                .toList();

        return Map.of("results", results);
    }

    // --------------------------------------------------
    // 6. RESCHEDULE SESSION
    // --------------------------------------------------

    private Map<String, Object> rescheduleSession(
            String callerId,
            String role,
            Map<String, Object> args
    ) {

        String sessionId = requiredString(args, "session_id");

        String newDatetimeRaw = requiredString(args, "new_datetime");

        SessionRecord session = store.findSession(sessionId);

        if (session == null) {
            throw ToolException.notFound(
                    "Session not found: " + sessionId
            );
        }

        // Authorization before revealing session state
        auth.requireAuthorizedStudent(
                callerId,
                role,
                session.student_id()
        );

        if ("cancelled".equalsIgnoreCase(session.status())) {
            throw ToolException.invalidRequest(
                    "Cannot reschedule a cancelled session ("
                            + session.session_id() + ")."
            );
        }

        OffsetDateTime now = store.getNow();

        OffsetDateTime currentStart = store.parseDateTime(session.start());

        if (!currentStart.toInstant().isAfter(now.toInstant())) {
            throw ToolException.invalidRequest(
                    "Cannot reschedule a session that has already started or passed ("
                            + session.session_id() + ")."
            );
        }

        // Minimum 12 hours notice
        long hoursUntilSession = Duration.between(
                now.toInstant(),
                currentStart.toInstant()
        ).toHours();

        if (hoursUntilSession < MIN_RESCHEDULE_NOTICE_HOURS) {

            throw ToolException.invalidRequest(
                    "Rescheduling requires at least "
                            + MIN_RESCHEDULE_NOTICE_HOURS
                            + " hours' notice prior to the session."
            );
        }

        OffsetDateTime newStart = store.parseDateTime(newDatetimeRaw)
                .withOffsetSameInstant(now.getOffset());

        if (!newStart.toInstant().isAfter(now.toInstant())) {

            throw ToolException.invalidRequest(
                    "New session time must be in the future relative to current time ("
                            + now + ")."
            );
        }

        // Winter break: December 30 to January 3
        if (isWinterBreak(newStart.toLocalDate())) {

            throw ToolException.invalidRequest(
                    "Sessions cannot be scheduled during winter break "
                            + "(December 30 to January 3)."
            );
        }

        SessionRecord updated = store.updateSessionStart(
                session.session_id(),
                newStart.toString()
        );

        // Audit log
        Map<String, Object> auditEvent = new LinkedHashMap<>();

        auditEvent.put("timestamp", now.toString());
        auditEvent.put("action", "reschedule_session");
        auditEvent.put("caller_id", callerId);
        auditEvent.put("role", role);
        auditEvent.put("session_id", updated.session_id());
        auditEvent.put("student_id", updated.student_id());
        auditEvent.put("old_start", session.start());
        auditEvent.put("new_start", updated.start());

        store.appendActionLog(auditEvent);

        Object sessionPayload = "coach".equals(role)
                ? updated.toCoachView()
                : updated.toFamilyOrTeenView();

        return Map.of("session", sessionPayload);
    }

    // --------------------------------------------------
    // 7. ESCALATE TO COACH
    // --------------------------------------------------

    private Map<String, Object> escalateToCoach(
            String callerId,
            String role,
            Map<String, Object> args
    ) {

        String studentId = requiredString(args, "student_id");

        String reason = requiredString(args, "reason");

        String summary = requiredString(args, "summary");

        StudentRecord student = auth.requireAuthorizedStudent(
                callerId,
                role,
                studentId
        );

        String coachId = student.coach_id();

        if (coachId == null || coachId.isBlank()) {

            throw ToolException.invalidRequest(
                    "Student " + student.student_id()
                            + " has no assigned coach."
            );
        }

        String taskId = store.nextTaskId();

        EscalationTask task = new EscalationTask(
                taskId,
                student.student_id(),
                coachId,
                reason.trim()
        );

        Map<String, Object> auditEvent = new LinkedHashMap<>();

        auditEvent.put("timestamp", store.getNow().toString());
        auditEvent.put("action", "escalate_to_coach");
        auditEvent.put("caller_id", callerId);
        auditEvent.put("role", role);
        auditEvent.put("task_id", task.task_id());
        auditEvent.put("student_id", task.student_id());
        auditEvent.put("coach_id", task.coach_id());
        auditEvent.put("reason", task.reason());
        auditEvent.put("summary", summary.trim());

        store.appendActionLog(auditEvent);

        return Map.of("task", task);
    }

    // --------------------------------------------------
    // 8. LOG FEEDBACK
    // --------------------------------------------------

    private Map<String, Object> logFeedback(
            String callerId,
            String role,
            Map<String, Object> args
    ) {

        String studentId = requiredString(args, "student_id");

        String text = requiredString(args, "text");

        StudentRecord student = auth.requireAuthorizedStudent(
                callerId,
                role,
                studentId
        );

        String feedbackId = store.nextFeedbackId();

        FeedbackEntry feedback = new FeedbackEntry(
                feedbackId,
                student.student_id()
        );

        Map<String, Object> auditEvent = new LinkedHashMap<>();

        auditEvent.put("timestamp", store.getNow().toString());
        auditEvent.put("action", "log_feedback");
        auditEvent.put("caller_id", callerId);
        auditEvent.put("role", role);
        auditEvent.put("feedback_id", feedback.feedback_id());
        auditEvent.put("student_id", feedback.student_id());
        auditEvent.put("text", text.trim());

        store.appendActionLog(auditEvent);

        return Map.of("feedback", feedback);
    }

    // --------------------------------------------------
    // HELPER METHODS
    // --------------------------------------------------

    private boolean isWinterBreak(LocalDate date) {

        MonthDay md = MonthDay.from(date);

        MonthDay dec30 = MonthDay.of(12, 30);

        MonthDay jan3 = MonthDay.of(1, 3);

        return !md.isBefore(dec30) || !md.isAfter(jan3);
    }

    private int compareUpdatedAt(String d1, String d2) {

        try {

            return LocalDate.parse(d1)
                    .compareTo(LocalDate.parse(d2));

        } catch (Exception e) {

            String s1 = d1 == null ? "" : d1;

            String s2 = d2 == null ? "" : d2;

            return s1.compareTo(s2);
        }
    }

    private String normalizeQuestion(String q) {

        if (q == null) {
            return "";
        }

        return q.toLowerCase(Locale.ROOT)
                .replaceAll("[^a-z0-9\\s]", " ")
                .trim()
                .replaceAll("\\s+", " ");
    }

    private List<String> tokenize(String text) {

        if (text == null || text.isBlank()) {
            return List.of();
        }

        return Arrays.stream(
                        text.toLowerCase(Locale.ROOT)
                                .split("[^a-z0-9]+")
                )
                .filter(t -> t.length() > 1 && !STOP_WORDS.contains(t))
                .distinct()
                .collect(Collectors.toList());
    }

    // Updated FAQ scoring:
    // Every meaningful query token must match.
    private int scoreFaq(
            FaqRecord faq,
            String rawQuery,
            List<String> tokens
    ) {

        String qLower = faq.question() == null
                ? ""
                : faq.question().toLowerCase(Locale.ROOT);

        String aLower = faq.answer() == null
                ? ""
                : faq.answer().toLowerCase(Locale.ROOT);

        String cLower = faq.category() == null
                ? ""
                : faq.category().toLowerCase(Locale.ROOT);

        String searchableText = qLower + " " + aLower + " " + cLower;

        if (tokens.isEmpty()) {
            return 0;
        }

        // All meaningful tokens must match
        boolean allTokensMatch = tokens.stream()
                .allMatch(searchableText::contains);

        if (!allTokensMatch) {
            return 0;
        }

        int score = 0;

        if (!rawQuery.isBlank() && qLower.contains(rawQuery)) {
            score += 20;
        }

        for (String token : tokens) {

            if (qLower.contains(token)) {
                score += 6;
            }

            if (aLower.contains(token)) {
                score += 3;
            }

            if (cLower.contains(token)) {
                score += 2;
            }
        }

        return score;
    }

    private String requiredString(
            Map<String, Object> args,
            String key
    ) {

        Object val = args.get(key);

        if (val == null || !(val instanceof String str) || str.isBlank()) {

            throw ToolException.invalidRequest(
                    "Missing or blank required argument: " + key
            );
        }

        return str.trim();
    }

    private String optionalString(
            Map<String, Object> args,
            String key
    ) {

        Object val = args.get(key);

        if (val == null) {
            return null;
        }

        if (!(val instanceof String str)) {

            throw ToolException.invalidRequest(
                    "Argument '" + key + "' must be a string."
            );
        }

        return str.trim();
    }

    // Response records
    private record FaqView(
            String faq_id,
            String question,
            String answer,
            String updated_at
    ) {}

    private record ScoredFaq(
            FaqRecord faq,
            int score
    ) {}
}
