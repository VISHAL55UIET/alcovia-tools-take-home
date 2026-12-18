package com.alcovia.tools.model;

import java.util.List;

public final class DomainModels {
    private DomainModels() {}

    public record MetaInfo(
            String now,
            String timezone,
            String note
    ) {}

    public record StudentRecord(
            String student_id,
            String name,
            int grade,
            String coach_id,
            List<String> parent_ids,
            String status,
            String joined_on,
            String phone
    ) {
        public StudentSummary toSummary() {
            return new StudentSummary(student_id, name.trim(), grade, coach_id, status);
        }
    }

    public record StudentSummary(
            String student_id,
            String name,
            int grade,
            String coach_id,
            String status
    ) {}

    public record ParentRecord(
            String parent_id,
            String name,
            List<String> student_ids,
            String phone,
            String email
    ) {}

    public record CoachRecord(
            String coach_id,
            String name,
            String email,
            List<String> student_ids
    ) {}

    public record Milestone(
            String milestone_id,
            String title,
            String status,
            String due_date
    ) {}

    public record Goal(
            String goal_id,
            String title,
            List<Milestone> milestones
    ) {}

    public record RoadmapRecord(
            String student_id,
            String updated_at,
            List<Goal> goals
    ) {}

    public record SessionRecord(
            String session_id,
            String student_id,
            String mentor_id,
            String mentor_name,
            String type,
            String start,
            int duration_min,
            String status,
            String internal_note,
            String summary_for_family
    ) {
        public SessionRecord withStart(String newStart) {
            return new SessionRecord(
                    session_id, student_id, mentor_id, mentor_name, type,
                    newStart, duration_min, status, internal_note, summary_for_family
            );
        }

        public SessionView toFamilyOrTeenView() {
            String summary = (summary_for_family == null || summary_for_family.isBlank())
                    ? null
                    : summary_for_family;
            return new SessionView(session_id, student_id, type, mentor_name, start, duration_min, status, summary);
        }

        public CoachSessionView toCoachView() {
            String summary = (summary_for_family == null || summary_for_family.isBlank())
                    ? null
                    : summary_for_family;
            return new CoachSessionView(session_id, student_id, type, mentor_name, start, duration_min, status, summary, internal_note);
        }
    }

    public record SessionView(
            String session_id,
            String student_id,
            String type,
            String mentor_name,
            String start,
            int duration_min,
            String status,
            String summary
    ) {}

    public record CoachSessionView(
            String session_id,
            String student_id,
            String type,
            String mentor_name,
            String start,
            int duration_min,
            String status,
            String summary,
            String internal_note
    ) {}

    public record ProgressLogRecord(
            String log_id,
            String student_id,
            String date,
            String text,
            String logged_by
    ) {}

    public record ProgressEntryView(
            String log_id,
            String student_id,
            String date,
            String text
    ) {}

    public record FaqRecord(
            String faq_id,
            String question,
            String answer,
            String category,
            String updated_at,
            String audience
    ) {}

    public record FaqView(
            String faq_id,
            String question,
            String answer,
            String updated_at
    ) {}

    public record EscalationTask(
            String task_id,
            String student_id,
            String coach_id,
            String reason
    ) {}

    public record FeedbackEntry(
            String feedback_id,
            String student_id
    ) {}
}