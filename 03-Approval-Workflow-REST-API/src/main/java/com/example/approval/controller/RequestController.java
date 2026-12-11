package com.example.approval.controller;

import com.example.approval.dto.common.ApiResponse;
import com.example.approval.dto.common.PageResponseDto;
import com.example.approval.dto.request.CreateRequestDto;
import com.example.approval.dto.request.RequestDecisionDto;
import com.example.approval.dto.request.RequestResponseDto;
import com.example.approval.dto.request.RequestSearchDto;
import com.example.approval.dto.request.UpdateRequestDto;
import com.example.approval.model.enums.RequestCategory;
import com.example.approval.model.enums.RequestPriority;
import com.example.approval.model.enums.RequestStatus;
import com.example.approval.service.RequestService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Approval request endpoints. Every operation identifies the acting user via X-User-Id. */
@RestController
@RequestMapping("/api/requests")
public class RequestController {

    private final RequestService requestService;

    public RequestController(RequestService requestService) {
        this.requestService = requestService;
    }

    @PostMapping
    public ResponseEntity<ApiResponse<RequestResponseDto>> create(
            @RequestHeader("X-User-Id") String actingUserId,
            @Valid @RequestBody CreateRequestDto dto) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.success("Request created", requestService.create(dto, actingUserId)));
    }

    @GetMapping
    public ResponseEntity<ApiResponse<PageResponseDto<RequestResponseDto>>> search(
            @RequestHeader("X-User-Id") String actingUserId,
            @RequestParam(required = false) RequestStatus status,
            @RequestParam(required = false) RequestPriority priority,
            @RequestParam(required = false) RequestCategory category,
            @RequestParam(required = false) String createdByUserId,
            @RequestParam(required = false) String assignedReviewerId,
            @RequestParam(defaultValue = "0") Integer page,
            @RequestParam(defaultValue = "20") Integer size) {
        RequestSearchDto filter = new RequestSearchDto(
                status, priority, category, createdByUserId, assignedReviewerId, page, size);
        return ResponseEntity.ok(
                ApiResponse.success("Requests fetched", requestService.search(filter, actingUserId)));
    }

    @GetMapping("/by-user/{userId}")
    public ResponseEntity<ApiResponse<PageResponseDto<RequestResponseDto>>> listByUser(
            @RequestHeader("X-User-Id") String actingUserId,
            @PathVariable String userId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return ResponseEntity.ok(ApiResponse.success(
                "Requests fetched", requestService.listByUser(userId, page, size, actingUserId)));
    }

    @GetMapping("/{id}")
    public ResponseEntity<ApiResponse<RequestResponseDto>> getById(
            @RequestHeader("X-User-Id") String actingUserId,
            @PathVariable String id) {
        return ResponseEntity.ok(
                ApiResponse.success("Request fetched", requestService.getById(id, actingUserId)));
    }

    @PutMapping("/{id}")
    public ResponseEntity<ApiResponse<RequestResponseDto>> update(
            @RequestHeader("X-User-Id") String actingUserId,
            @PathVariable String id,
            @Valid @RequestBody UpdateRequestDto dto) {
        return ResponseEntity.ok(
                ApiResponse.success("Request updated", requestService.update(id, dto, actingUserId)));
    }

    @PostMapping("/{id}/submit")
    public ResponseEntity<ApiResponse<RequestResponseDto>> submit(
            @RequestHeader("X-User-Id") String actingUserId,
            @PathVariable String id) {
        return ResponseEntity.ok(
                ApiResponse.success("Request submitted", requestService.submit(id, actingUserId)));
    }

    @PatchMapping("/{id}/assign/{reviewerId}")
    public ResponseEntity<ApiResponse<RequestResponseDto>> assign(
            @RequestHeader("X-User-Id") String actingUserId,
            @PathVariable String id,
            @PathVariable String reviewerId) {
        return ResponseEntity.ok(
                ApiResponse.success("Reviewer assigned", requestService.assign(id, reviewerId, actingUserId)));
    }

    @PostMapping("/{id}/approve")
    public ResponseEntity<ApiResponse<RequestResponseDto>> approve(
            @RequestHeader("X-User-Id") String actingUserId,
            @PathVariable String id,
            @RequestBody(required = false) @Valid RequestDecisionDto dto) {
        return ResponseEntity.ok(
                ApiResponse.success("Request approved", requestService.approve(id, dto, actingUserId)));
    }

    @PostMapping("/{id}/reject")
    public ResponseEntity<ApiResponse<RequestResponseDto>> reject(
            @RequestHeader("X-User-Id") String actingUserId,
            @PathVariable String id,
            @RequestBody(required = false) @Valid RequestDecisionDto dto) {
        return ResponseEntity.ok(
                ApiResponse.success("Request rejected", requestService.reject(id, dto, actingUserId)));
    }

    @PostMapping("/{id}/escalate")
    public ResponseEntity<ApiResponse<RequestResponseDto>> escalate(
            @RequestHeader("X-User-Id") String actingUserId,
            @PathVariable String id) {
        return ResponseEntity.ok(
                ApiResponse.success("Request escalated", requestService.escalate(id, actingUserId)));
    }

    @PostMapping("/{id}/close")
    public ResponseEntity<ApiResponse<RequestResponseDto>> close(
            @RequestHeader("X-User-Id") String actingUserId,
            @PathVariable String id) {
        return ResponseEntity.ok(
                ApiResponse.success("Request closed", requestService.close(id, actingUserId)));
    }

    @PostMapping("/{id}/archive")
    public ResponseEntity<ApiResponse<RequestResponseDto>> archive(
            @RequestHeader("X-User-Id") String actingUserId,
            @PathVariable String id) {
        return ResponseEntity.ok(
                ApiResponse.success("Request archived", requestService.archive(id, actingUserId)));
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<ApiResponse<String>> delete(
            @RequestHeader("X-User-Id") String actingUserId,
            @PathVariable String id) {
        return ResponseEntity.ok(
                ApiResponse.success("Request deleted", requestService.delete(id, actingUserId)));
    }
}
