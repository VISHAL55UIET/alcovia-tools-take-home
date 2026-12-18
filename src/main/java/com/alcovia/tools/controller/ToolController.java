package com.alcovia.tools.controller;

import com.alcovia.tools.exception.ToolException;
import com.alcovia.tools.model.ApiModels.ToolRequest;
import com.alcovia.tools.model.ApiModels.ToolResponse;
import com.alcovia.tools.model.ApiModels.ToolsListData;
import com.alcovia.tools.service.ToolRegistry;
import com.alcovia.tools.service.ToolService;
import com.alcovia.tools.store.DataStore;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
public class ToolController {

    private final ToolRegistry registry;
    private final ToolService toolService;
    private final DataStore dataStore;

    public ToolController(ToolRegistry registry, ToolService toolService, DataStore dataStore) {
        this.registry = registry;
        this.toolService = toolService;
        this.dataStore = dataStore;
    }

    @GetMapping("/tools")
    public ResponseEntity<ToolResponse> getTools() {
        return ResponseEntity.ok(ToolResponse.success(new ToolsListData(registry.getDefinitions())));
    }

    @PostMapping("/tools/{toolName}")
    public ResponseEntity<ToolResponse> invokeTool(
            @PathVariable String toolName,
            @RequestBody ToolRequest request
    ) {
        Object data = toolService.execute(toolName, request);
        return ResponseEntity.ok(ToolResponse.success(data));
    }

    @PostMapping("/reset")
    public ResponseEntity<ToolResponse> reset() {
        dataStore.loadOrReset();
        return ResponseEntity.ok(ToolResponse.success(Map.of("reset", true)));
    }

    @ExceptionHandler(ToolException.class)
    public ResponseEntity<ToolResponse> handleToolException(ToolException ex) {
        return ResponseEntity.ok(ToolResponse.failure(ex.getCode(), ex.getMessage()));
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ToolResponse> handleUnexpectedException(Exception ex) {
        return ResponseEntity.ok(ToolResponse.failure("invalid_request", ex.getMessage()));
    }
}