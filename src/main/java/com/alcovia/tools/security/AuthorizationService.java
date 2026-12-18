package com.alcovia.tools.security;

import com.alcovia.tools.exception.ToolException;
import com.alcovia.tools.model.DomainModels.CoachRecord;
import com.alcovia.tools.model.DomainModels.ParentRecord;
import com.alcovia.tools.model.DomainModels.StudentRecord;
import com.alcovia.tools.store.DataStore;
import org.springframework.stereotype.Service;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

@Service
public class AuthorizationService {
    private static final Set<String> VALID_ROLES = Set.of("teen", "parent", "coach");

    private final DataStore store;

    public AuthorizationService(DataStore store) {
        this.store = store;
    }

    public String normalizeAndValidateRole(String role) {
        if (role == null || role.isBlank()) {
            throw ToolException.invalidRequest("Missing or blank 'role'.");
        }
        String norm = role.trim().toLowerCase();
        if (!VALID_ROLES.contains(norm)) {
            throw ToolException.invalidRequest("Invalid 'role': " + role + ". Expected teen, parent, or coach.");
        }
        return norm;
    }

    public String normalizeAndValidateCallerId(String callerId) {
        if (callerId == null || callerId.isBlank()) {
            throw ToolException.invalidRequest("Missing or blank 'caller_id'.");
        }
        return DataStore.normalizeId(callerId);
    }
    public Set<String> authorizedStudentIds(String callerId, String role) {
        String normRole = normalizeAndValidateRole(role);
        String normCaller = normalizeAndValidateCallerId(callerId);

        return switch (normRole) {
            case "teen" -> {
                StudentRecord student = store.findStudent(normCaller);
                if (student == null) {
                    throw ToolException.forbidden("Unknown or unauthorized teen caller: " + callerId);
                }
                Set<String> ids = new LinkedHashSet<>();
                ids.add(student.student_id());
                yield ids;
            }
            case "parent" -> {
                ParentRecord parent = store.findParent(normCaller);
                if (parent == null) {
                    throw ToolException.forbidden("Unknown or unauthorized parent caller: " + callerId);
                }
                Set<String> ids = new LinkedHashSet<>();
                if (parent.student_ids() != null) {
                    ids.addAll(parent.student_ids());
                }
                for (StudentRecord s : store.allStudents()) {
                    if (s.parent_ids() != null && s.parent_ids().contains(normCaller)) {
                        ids.add(s.student_id());
                    }
                }
                yield ids;
            }
            case "coach" -> {
                CoachRecord coach = store.findCoach(normCaller);
                if (coach == null) {
                    throw ToolException.forbidden("Unknown or unauthorized coach caller: " + callerId);
                }
                Set<String> ids = new LinkedHashSet<>();
                if (coach.student_ids() != null) {
                    ids.addAll(coach.student_ids());
                }
                for (StudentRecord s : store.allStudents()) {
                    if (normCaller.equals(s.coach_id())) {
                        ids.add(s.student_id());
                    }
                }
                yield ids;
            }
            default -> throw ToolException.invalidRequest("Unsupported role: " + role);
        };
    }
    public StudentRecord requireAuthorizedStudent(String callerId, String role, String targetStudentId) {
        Set<String> allowed = authorizedStudentIds(callerId, role);
        if (targetStudentId == null || targetStudentId.isBlank()) {
            throw ToolException.invalidRequest("Missing required argument: student_id");
        }
        String normTarget = DataStore.normalizeId(targetStudentId);
        if (!allowed.contains(normTarget)) {
            throw ToolException.forbidden("Caller " + callerId + " (" + role + ") is not authorized for student " + targetStudentId);
        }
        StudentRecord student = store.findStudent(normTarget);
        if (student == null) {
            throw ToolException.notFound("Student not found: " + targetStudentId);
        }
        return student;
    }

    public List<StudentRecord> authorizedStudents(String callerId, String role) {
        Set<String> allowed = authorizedStudentIds(callerId, role);
        return store.allStudents().stream()
                .filter(s -> allowed.contains(s.student_id()))
                .toList();
    }
}