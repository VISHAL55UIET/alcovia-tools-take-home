package com.alcovia.tools.exception;

public class ToolException extends RuntimeException {
    private final String code;

    public ToolException(String code, String message) {
        super(message);
        this.code = code;
    }

    public String getCode() {
        return code;
    }

    public static ToolException forbidden(String message) {
        return new ToolException("forbidden", message);
    }

    public static ToolException notFound(String message) {
        return new ToolException("not_found", message);
    }

    public static ToolException invalidRequest(String message) {
        return new ToolException("invalid_request", message);
    }

    public static ToolException needsClarification(String message) {
        return new ToolException("needs_clarification", message);
    }
}