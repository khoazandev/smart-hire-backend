package com.smarthire.backend.features.interview.controller;

import com.smarthire.backend.core.exception.BadRequestException;
import com.smarthire.backend.features.interview.dto.CreateInterviewRequest;
import com.smarthire.backend.features.interview.dto.InterviewResponse;
import com.smarthire.backend.features.interview.dto.UpdateInterviewRequest;
import com.smarthire.backend.features.interview.service.InterviewService;
import com.smarthire.backend.infrastructure.ai.service.AiService;
import com.smarthire.backend.shared.dto.ApiResponse;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/interviews")
@RequiredArgsConstructor
public class InterviewController {

    private final InterviewService interviewService;
    private final AiService aiService;
    private final ObjectMapper objectMapper = JsonMapper.builder().build();

    @PostMapping
    @PreAuthorize("hasAnyRole('HR', 'ADMIN')")
    public ResponseEntity<ApiResponse<InterviewResponse>> createInterview(
            @Valid @RequestBody CreateInterviewRequest request) {
        InterviewResponse response = interviewService.createInterview(request);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.success("Interview scheduled successfully", response));
    }

    @GetMapping("/{id}")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<ApiResponse<InterviewResponse>> getInterviewById(@PathVariable Long id) {
        InterviewResponse response = interviewService.getInterviewById(id);
        return ResponseEntity.ok(ApiResponse.success(response));
    }

    @GetMapping("/application/{applicationId}")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<ApiResponse<List<InterviewResponse>>> getInterviewsByApplication(
            @PathVariable Long applicationId) {
        List<InterviewResponse> responses = interviewService.getInterviewsByApplication(applicationId);
        return ResponseEntity.ok(ApiResponse.success(responses));
    }

    @GetMapping("/my")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<ApiResponse<List<InterviewResponse>>> getMyInterviews() {
        List<InterviewResponse> responses = interviewService.getMyInterviews();
        return ResponseEntity.ok(ApiResponse.success(responses));
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasAnyRole('HR', 'ADMIN')")
    public ResponseEntity<ApiResponse<InterviewResponse>> updateInterview(
            @PathVariable Long id,
            @Valid @RequestBody UpdateInterviewRequest request) {
        InterviewResponse response = interviewService.updateInterview(id, request);
        return ResponseEntity.ok(ApiResponse.success("Interview updated successfully", response));
    }

    @PatchMapping("/{id}/status")
    @PreAuthorize("hasAnyRole('HR', 'ADMIN')")
    public ResponseEntity<ApiResponse<InterviewResponse>> changeStatus(
            @PathVariable Long id,
            @RequestBody Map<String, String> body) {
        InterviewResponse response = interviewService.changeStatus(id, body.get("status"));
        return ResponseEntity.ok(ApiResponse.success("Interview status updated", response));
    }

    @DeleteMapping("/{id}")
    @PreAuthorize("hasAnyRole('HR', 'ADMIN')")
    public ResponseEntity<ApiResponse<Void>> deleteInterview(@PathVariable Long id) {
        interviewService.deleteInterview(id);
        return ResponseEntity.ok(ApiResponse.success("Interview deleted successfully", null));
    }

    // =========================================================================
    // M3.4 & M3.5 AI Endpoints
    // =========================================================================

    @GetMapping("/application/{applicationId}/generate-questions")
    @PreAuthorize("hasAnyRole('HR', 'ADMIN')")
    public ResponseEntity<ApiResponse<Object>> generateQuestions(@PathVariable Long applicationId) {
        String jsonResult = interviewService.generateQuestions(applicationId);
        try {
            return ResponseEntity.ok(ApiResponse.success("Generated questions", objectMapper.readTree(jsonResult)));
        } catch (Exception e) {
            return ResponseEntity.ok(ApiResponse.success("Generated questions", jsonResult));
        }
    }

    @PostMapping("/evaluate-answer")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<ApiResponse<Object>> evaluateAnswer(@RequestBody Map<String, String> body) {
        String jobTitle = body.getOrDefault("jobTitle", "Unknown Job");
        String question = body.get("question");
        String answer = body.get("answer");
        if (question == null || question.isBlank() || answer == null || answer.isBlank()) {
            throw new BadRequestException("Question and answer are required");
        }

        String jsonResult = aiService.evaluateVirtualInterviewAnswer(jobTitle, question, answer);
        try {
            return ResponseEntity.ok(ApiResponse.success("Evaluated answer", objectMapper.readTree(jsonResult)));
        } catch (Exception e) {
            return ResponseEntity.ok(ApiResponse.success("Evaluated answer", jsonResult));
        }
    }
}
