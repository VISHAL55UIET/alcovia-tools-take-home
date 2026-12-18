package com.alcovia.tools.model;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.util.List;
import java.util.Map;

public final class ApiModels {
    private ApiModels() {}

    public record ToolRequest(
            String caller_id,
            String role,
            Map<String, Object> args
    ) {}

    public record ApiError(
            String code,
            String message
    ) {}

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record ToolResponse(
            boolean ok,
            Object data,
            ApiError error
    ) {
        public static ToolResponse success(Object data) {
            return new ToolResponse(true, data, null);
        }

        public static ToolResponse failure(String code, String message) {
            return new ToolResponse(false, null, new ApiError(code, message));
        }
    }

    public record ToolDefinition(
            String name,
            String description,
            Map<String, Object> input_schema
    ) {}

    public record ToolsListData(
            List<ToolDefinition> tools
    ) {}
}