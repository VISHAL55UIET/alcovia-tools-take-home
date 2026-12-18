
package com.alcovia.tools.store;

import com.alcovia.tools.exception.ToolException;
import com.alcovia.tools.model.DomainModels.*;

import jakarta.annotation.PostConstruct;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

// Jackson 3 imports
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

@Component
public class DataStore {

    private static final List<DateTimeFormatter> DATE_FORMATTERS = List.of(
            DateTimeFormatter.ISO_LOCAL_DATE,
            DateTimeFormatter.ofPattern("dd/MM/yyyy")
    );
    private final ObjectMapper objectMapper;
    private final Path dataDir;
    private final Path actionsLogPath;

    private ZoneId zoneId = ZoneId.of("Asia/Kolkata");

    private OffsetDateTime now =
            OffsetDateTime.parse("2026-12-21T10:00:00+05:30");

    private Map<String, StudentRecord> studentsById = new LinkedHashMap<>();
    private Map<String, ParentRecord> parentsById = new LinkedHashMap<>();
    private Map<String, CoachRecord> coachesById = new LinkedHashMap<>();
    private Map<String, RoadmapRecord> roadmapsByStudentId = new LinkedHashMap<>();
    private Map<String, SessionRecord> sessionsById = new LinkedHashMap<>();

    private List<ProgressLogRecord> progressLogs = new ArrayList<>();
    private List<FaqRecord> faqs = new ArrayList<>();

    private final AtomicInteger taskCounter = new AtomicInteger(1);
    private final AtomicInteger feedbackCounter = new AtomicInteger(1);

    public DataStore(
            ObjectMapper objectMapper,
            @Value("${alcovia.data-dir:data}") String dataDirProp,
            @Value("${alcovia.actions-log:actions_log.jsonl}") String actionsLogProp
    ) {
        this.objectMapper = objectMapper;
        this.dataDir = resolvePath(dataDirProp);
        this.actionsLogPath = resolvePath(actionsLogProp);
    }

    private Path resolvePath(String raw) {

        Path candidate = Paths.get(raw);

        if (candidate.isAbsolute() || Files.exists(candidate)) {
            return candidate;
        }

        Path parentCandidate = Paths.get("..").resolve(raw);

        return Files.exists(parentCandidate)
                ? parentCandidate
                : candidate;
    }

    @PostConstruct
    public synchronized void loadOrReset() {

        try {

            MetaInfo meta = objectMapper.readValue(
                    dataDir.resolve("meta.json").toFile(),
                    MetaInfo.class
            );

            this.zoneId = (meta.timezone() != null && !meta.timezone().isBlank())
                    ? ZoneId.of(meta.timezone().trim())
                    : ZoneId.of("Asia/Kolkata");

            this.now = parseDateTime(meta.now());

            // Load students
            List<StudentRecord> rawStudents = objectMapper.readValue(
                    dataDir.resolve("students.json").toFile(),
                    new TypeReference<>() {}
            );

            Map<String, StudentRecord> loadedStudents = new LinkedHashMap<>();

            for (StudentRecord s : rawStudents) {

                String sid = normalizeId(s.student_id());
                String cid = normalizeId(s.coach_id());

                List<String> pids = s.parent_ids() == null
                        ? List.of()
                        : s.parent_ids().stream()
                        .map(DataStore::normalizeId)
                        .toList();

                loadedStudents.put(sid, new StudentRecord(
                        sid,
                        s.name() == null ? "" : s.name().trim(),
                        s.grade(),
                        cid,
                        pids,
                        s.status() == null ? "active" : s.status().trim(),
                        s.joined_on(),
                        s.phone()
                ));
            }

            this.studentsById = loadedStudents;

            // Load parents
            List<ParentRecord> rawParents = objectMapper.readValue(
                    dataDir.resolve("parents.json").toFile(),
                    new TypeReference<>() {}
            );

            Map<String, ParentRecord> loadedParents = new LinkedHashMap<>();

            for (ParentRecord p : rawParents) {

                String pid = normalizeId(p.parent_id());

                List<String> sids = p.student_ids() == null
                        ? List.of()
                        : p.student_ids().stream()
                        .map(DataStore::normalizeId)
                        .toList();

                loadedParents.put(pid, new ParentRecord(
                        pid,
                        p.name(),
                        sids,
                        p.phone(),
                        p.email()
                ));
            }

            this.parentsById = loadedParents;

            // Load coaches
            List<CoachRecord> rawCoaches = objectMapper.readValue(
                    dataDir.resolve("coaches.json").toFile(),
                    new TypeReference<>() {}
            );

            Map<String, CoachRecord> loadedCoaches = new LinkedHashMap<>();

            for (CoachRecord c : rawCoaches) {

                String cid = normalizeId(c.coach_id());

                List<String> sids = c.student_ids() == null
                        ? List.of()
                        : c.student_ids().stream()
                        .map(DataStore::normalizeId)
                        .toList();

                loadedCoaches.put(cid, new CoachRecord(
                        cid,
                        c.name(),
                        c.email(),
                        sids
                ));
            }

            this.coachesById = loadedCoaches;

            // Load roadmaps
            List<RoadmapRecord> rawRoadmaps = objectMapper.readValue(
                    dataDir.resolve("roadmaps.json").toFile(),
                    new TypeReference<>() {}
            );

            Map<String, RoadmapRecord> loadedRoadmaps = new LinkedHashMap<>();

            for (RoadmapRecord r : rawRoadmaps) {

                String sid = normalizeId(r.student_id());

                loadedRoadmaps.put(sid, new RoadmapRecord(
                        sid,
                        r.updated_at(),
                        r.goals()
                ));
            }

            this.roadmapsByStudentId = loadedRoadmaps;

            // Load sessions and deduplicate by session_id
            List<SessionRecord> rawSessions = objectMapper.readValue(
                    dataDir.resolve("sessions.json").toFile(),
                    new TypeReference<>() {}
            );

            Map<String, SessionRecord> loadedSessions = new LinkedHashMap<>();

            for (SessionRecord sess : rawSessions) {

                String sessId = normalizeId(sess.session_id());
                String sid = normalizeId(sess.student_id());

                String normalizedStart = parseDateTime(sess.start())
                        .withOffsetSameInstant(now.getOffset())
                        .toString();

                loadedSessions.putIfAbsent(sessId, new SessionRecord(
                        sessId,
                        sid,
                        normalizeId(sess.mentor_id()),
                        sess.mentor_name(),
                        sess.type(),
                        normalizedStart,
                        sess.duration_min(),
                        sess.status(),
                        sess.internal_note(),
                        sess.summary_for_family()
                ));
            }

            this.sessionsById = loadedSessions;
            List<ProgressLogRecord> rawLogs = objectMapper.readValue(
                    dataDir.resolve("progress_logs.json").toFile(),
                    new TypeReference<>() {}
            );

            List<ProgressLogRecord> loadedLogs = new ArrayList<>();

            for (ProgressLogRecord log : rawLogs) {

                LocalDate parsedDate = parseDate(log.date());

                loadedLogs.add(new ProgressLogRecord(
                        normalizeId(log.log_id()),
                        normalizeId(log.student_id()),
                        parsedDate.toString(),
                        log.text(),
                        normalizeId(log.logged_by())
                ));
            }

            loadedLogs.sort(
                    Comparator.comparing(l -> LocalDate.parse(l.date()))
            );

            this.progressLogs = loadedLogs;
            List<FaqRecord> rawFaqs = objectMapper.readValue(
                    dataDir.resolve("faqs.json").toFile(),
                    new TypeReference<>() {}
            );

            this.faqs = rawFaqs == null
                    ? List.of()
                    : List.copyOf(rawFaqs);

            taskCounter.set(1);
            feedbackCounter.set(1);
            if (actionsLogPath.getParent() != null) {
                Files.createDirectories(actionsLogPath.getParent());
            }

            Files.writeString(
                    actionsLogPath,
                    "",
                    StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE,
                    StandardOpenOption.TRUNCATE_EXISTING
            );

        } catch (IOException e) {

            throw new IllegalStateException(
                    "Failed to load Alcovia dataset from " + dataDir,
                    e
            );
        }
    }

    public static String normalizeId(String raw) {

        return raw == null
                ? null
                : raw.trim().toUpperCase();
    }

    public ZoneId getZoneId() {
        return zoneId;
    }

    public OffsetDateTime getNow() {
        return now;
    }

    public OffsetDateTime parseDateTime(String raw) {

        if (raw == null || raw.isBlank()) {
            throw ToolException.invalidRequest(
                    "Datetime value must not be empty."
            );
        }

        String trimmed = raw.trim();

        try {
            return OffsetDateTime.parse(trimmed);
        } catch (DateTimeParseException ignored) {
        }

        try {
            return Instant.parse(trimmed)
                    .atZone(zoneId)
                    .toOffsetDateTime();
        } catch (DateTimeParseException ignored) {
        }

        try {
            return LocalDateTime.parse(trimmed)
                    .atZone(zoneId)
                    .toOffsetDateTime();
        } catch (DateTimeParseException ignored) {
        }

        throw ToolException.invalidRequest(
                "Invalid ISO datetime format: " + raw
        );
    }

    public LocalDate parseDate(String raw) {

        if (raw == null || raw.isBlank()) {
            throw ToolException.invalidRequest(
                    "Date value must not be empty."
            );
        }

        String trimmed = raw.trim();

        for (DateTimeFormatter formatter : DATE_FORMATTERS) {

            try {
                return LocalDate.parse(trimmed, formatter);
            } catch (DateTimeParseException ignored) {
            }
        }

        throw ToolException.invalidRequest(
                "Unsupported date format: " + raw
        );
    }

    public synchronized StudentRecord findStudent(String studentId) {

        if (studentId == null) {
            return null;
        }

        return studentsById.get(normalizeId(studentId));
    }

    public synchronized ParentRecord findParent(String parentId) {

        if (parentId == null) {
            return null;
        }

        return parentsById.get(normalizeId(parentId));
    }

    public synchronized CoachRecord findCoach(String coachId) {

        if (coachId == null) {
            return null;
        }

        return coachesById.get(normalizeId(coachId));
    }

    public synchronized List<StudentRecord> allStudents() {

        return new ArrayList<>(studentsById.values());
    }

    public synchronized RoadmapRecord findRoadmap(String studentId) {

        if (studentId == null) {
            return null;
        }

        return roadmapsByStudentId.get(normalizeId(studentId));
    }

    public synchronized SessionRecord findSession(String sessionId) {

        if (sessionId == null) {
            return null;
        }

        return sessionsById.get(normalizeId(sessionId));
    }

    public synchronized List<SessionRecord> sessionsForStudent(String studentId) {

        String normId = normalizeId(studentId);

        List<SessionRecord> result = new ArrayList<>();

        for (SessionRecord s : sessionsById.values()) {

            if (s.student_id().equals(normId)) {
                result.add(s);
            }
        }

        result.sort(
                Comparator.comparing(
                        s -> parseDateTime(s.start()).toInstant()
                )
        );

        return result;
    }

    public synchronized SessionRecord updateSessionStart(
            String sessionId,
            String newStartIso
    ) {

        String normId = normalizeId(sessionId);

        SessionRecord current = sessionsById.get(normId);

        if (current == null) {
            throw ToolException.notFound(
                    "Session not found: " + sessionId
            );
        }

        SessionRecord updated = current.withStart(newStartIso);

        sessionsById.put(normId, updated);

        return updated;
    }

    public synchronized List<ProgressLogRecord> logsForStudent(String studentId) {
        String normId = normalizeId(studentId);
        List<ProgressLogRecord> result = new ArrayList<>();
        for (ProgressLogRecord log : progressLogs) {
            if (log.student_id().equals(normId)) {
                result.add(log);
            }
        }
        result.sort(
                Comparator.comparing(l -> LocalDate.parse(l.date()))
        );
        return Collections.unmodifiableList(result);
    }
    public synchronized List<FaqRecord> allFaqs() {
        return faqs;
    }
    public synchronized String nextTaskId() {
        return String.format(
                "T-%04d",
                taskCounter.getAndIncrement()
        );
    }
    public synchronized String nextFeedbackId() {
        return String.format(
                "FB-%04d",
                feedbackCounter.getAndIncrement()
        );
    }
    public synchronized void appendActionLog(Map<String, Object> record) {
        try {
            String line = objectMapper.writeValueAsString(record)
                    + System.lineSeparator();
            Files.writeString(
                    actionsLogPath,
                    line,
                    StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE,
                    StandardOpenOption.APPEND
            );
        } catch (IOException e) {
            throw new IllegalStateException(
                    "Failed to append to actions log",
                    e
            );
        }
    }
    public Path getActionsLogPath() {
        return actionsLogPath;
    }
}
