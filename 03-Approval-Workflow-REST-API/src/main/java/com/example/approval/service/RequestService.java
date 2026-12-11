package com.example.approval.service;

import com.example.approval.dto.common.PageResponseDto;
import com.example.approval.dto.request.CreateRequestDto;
import com.example.approval.dto.request.RequestDecisionDto;
import com.example.approval.dto.request.RequestResponseDto;
import com.example.approval.dto.request.RequestSearchDto;
import com.example.approval.dto.request.UpdateRequestDto;
import com.example.approval.exception.BadRequestException;
import com.example.approval.exception.ForbiddenException;
import com.example.approval.exception.ResourceNotFoundException;
import com.example.approval.mapper.DtoMapper;
import com.example.approval.model.ApprovalRequest;
import com.example.approval.model.User;
import com.example.approval.model.enums.ActorRole;
import com.example.approval.model.enums.DecisionOutcome;
import com.example.approval.model.enums.HistoryAction;
import com.example.approval.model.enums.RequestStatus;
import com.example.approval.model.enums.Role;
import com.example.approval.repository.RequestRepository;
import com.example.approval.repository.UserRepository;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.springframework.stereotype.Service;

@Service
public class RequestService {

    private static final Duration SLA_DURATION = Duration.ofDays(3);

    private final RequestRepository requests;
    private final UserRepository users;
    private final RequestNumberService requestNumbers;

    public RequestService(
            RequestRepository requests,
            UserRepository users,
            RequestNumberService requestNumbers) {
        this.requests = requests;
        this.users = users;
        this.requestNumbers = requestNumbers;
    }

    public User activeUser(String actingUserId) {
        if (actingUserId == null || actingUserId.isBlank()) {
            throw new BadRequestException("X-User-Id header is required");
        }
        User user = users.findById(actingUserId.trim())
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));
        if (!Boolean.TRUE.equals(user.getActive())) {
            throw new ForbiddenException("User is inactive");
        }
        return user;
    }

    public RequestResponseDto create(CreateRequestDto dto, String actingUserId) {
        User actor = activeUser(actingUserId);
        Instant now = Instant.now();

        ApprovalRequest req = new ApprovalRequest();
        req.setRequestNo(requestNumbers.next());
        req.setTitle(dto.title().trim());
        req.setDescription(dto.description().trim());
        req.setCategory(dto.category());
        req.setPriority(dto.priority());
        req.setStatus(RequestStatus.DRAFT);
        req.setCreatedBy(snapshotOf(actor));
        req.setArchived(false);
        req.setDeleted(false);
        req.setHistory(new ArrayList<>());
        req.setCreatedAt(now);
        req.setUpdatedAt(now);
        req.setVersion(0L);
        appendHistory(req, HistoryAction.CREATED, null, RequestStatus.DRAFT, actor, "Request created", now);

        return DtoMapper.request(requests.save(req));
    }

    public PageResponseDto<RequestResponseDto> search(RequestSearchDto filter, String actingUserId) {
        User actor = activeUser(actingUserId);

        List<ApprovalRequest> base = actor.getRole() == Role.USER
                ? requests.findByCreatedByUserIdAndDeletedFalseOrderByCreatedAtDesc(actor.getId())
                : requests.findByDeletedFalseOrderByCreatedAtDesc();

        List<ApprovalRequest> filtered = base.stream()
                .filter(r -> filter.status() == null || r.getStatus() == filter.status())
                .filter(r -> filter.priority() == null || r.getPriority() == filter.priority())
                .filter(r -> filter.category() == null || r.getCategory() == filter.category())
                .filter(r -> filter.createdByUserId() == null || filter.createdByUserId().isBlank()
                        || (r.getCreatedBy() != null && filter.createdByUserId().equals(r.getCreatedBy().getUserId())))
                .filter(r -> filter.assignedReviewerId() == null || filter.assignedReviewerId().isBlank()
                        || (r.getAssignedReviewer() != null
                                && filter.assignedReviewerId().equals(r.getAssignedReviewer().getUserId())))
                .toList();

        int page = filter.page() != null ? filter.page() : 0;
        int size = filter.size() != null ? filter.size() : 20;
        return paginate(filtered, page, size);
    }

    public PageResponseDto<RequestResponseDto> listByUser(
            String userId, int page, int size, String actingUserId) {
        User actor = activeUser(actingUserId);
        if (actor.getRole() == Role.USER && !Objects.equals(actor.getId(), userId)) {
            throw new ForbiddenException("Users can only view their own requests");
        }
        List<ApprovalRequest> items = requests.findByCreatedByUserIdAndDeletedFalseOrderByCreatedAtDesc(userId);
        return paginate(items, page, size);
    }

    public RequestResponseDto getById(String id, String actingUserId) {
        User actor = activeUser(actingUserId);
        ApprovalRequest req = loadNonDeleted(id);
        if (actor.getRole() == Role.USER && !isCreator(req, actor)) {
            throw new ForbiddenException("Users can only view their own requests");
        }
        return DtoMapper.request(req);
    }

    public RequestResponseDto update(String id, UpdateRequestDto dto, String actingUserId) {
        User actor = activeUser(actingUserId);
        ApprovalRequest req = loadNonDeleted(id);
        if (!isCreator(req, actor)) {
            throw new ForbiddenException("Only the creator can update this request");
        }
        if (req.getStatus() != RequestStatus.DRAFT) {
            throw new BadRequestException("Only DRAFT requests can be updated");
        }

        Instant now = Instant.now();
        req.setTitle(dto.title().trim());
        req.setDescription(dto.description().trim());
        req.setCategory(dto.category());
        req.setPriority(dto.priority());
        req.setUpdatedAt(now);
        req.setVersion(nextVersion(req));

        return DtoMapper.request(requests.save(req));
    }

    public RequestResponseDto submit(String id, String actingUserId) {
        User actor = activeUser(actingUserId);
        ApprovalRequest req = loadNonDeleted(id);
        if (!isCreator(req, actor)) {
            throw new ForbiddenException("Only the creator can submit this request");
        }
        if (req.getStatus() != RequestStatus.DRAFT) {
            throw new BadRequestException("Only DRAFT requests can be submitted");
        }

        Instant now = Instant.now();
        RequestStatus from = req.getStatus();
        req.setStatus(RequestStatus.PENDING);
        req.setSubmittedAt(now);
        req.setSla(new ApprovalRequest.SlaInfo(now.plus(SLA_DURATION), false, null));
        appendHistory(req, HistoryAction.SUBMITTED, from, RequestStatus.PENDING, actor, "Submitted for approval", now);

        return DtoMapper.request(requests.save(req));
    }

    public RequestResponseDto assign(String id, String reviewerId, String actingUserId) {
        User actor = activeUser(actingUserId);
        if (actor.getRole() != Role.ADMIN) {
            throw new ForbiddenException("Only ADMIN can assign a reviewer");
        }

        ApprovalRequest req = loadNonDeleted(id);
        User reviewer = users.findById(reviewerId)
                .orElseThrow(() -> new ResourceNotFoundException("Reviewer not found"));
        if (!Boolean.TRUE.equals(reviewer.getActive())) {
            throw new BadRequestException("Reviewer is inactive");
        }
        if (reviewer.getRole() != Role.REVIEWER) {
            throw new BadRequestException("Assigned user must have REVIEWER role");
        }

        Instant now = Instant.now();
        req.setAssignedReviewer(snapshotOf(reviewer));
        appendHistory(
                req,
                HistoryAction.ASSIGNED,
                req.getStatus(),
                req.getStatus(),
                actor,
                "Assigned to " + reviewer.getName(),
                now);

        return DtoMapper.request(requests.save(req));
    }

    public RequestResponseDto approve(String id, RequestDecisionDto dto, String actingUserId) {
        return decide(id, DecisionOutcome.APPROVED, dto, actingUserId);
    }

    public RequestResponseDto reject(String id, RequestDecisionDto dto, String actingUserId) {
        return decide(id, DecisionOutcome.REJECTED, dto, actingUserId);
    }

    public RequestResponseDto escalate(String id, String actingUserId) {
        User actor = activeUser(actingUserId);
        if (actor.getRole() != Role.REVIEWER && actor.getRole() != Role.ADMIN) {
            throw new ForbiddenException("Only REVIEWER or ADMIN can escalate requests");
        }

        ApprovalRequest req = loadNonDeleted(id);
        if (req.getStatus() != RequestStatus.PENDING) {
            throw new BadRequestException("Only PENDING requests can be escalated");
        }

        Instant now = Instant.now();
        if (req.getSla() == null || req.getSla().getDueAt() == null || now.isBefore(req.getSla().getDueAt())) {
            throw new BadRequestException("SLA deadline has not passed");
        }

        RequestStatus from = req.getStatus();
        req.setStatus(RequestStatus.ESCALATED);
        req.setEscalatedAt(now);
        req.getSla().setBreached(true);
        req.getSla().setBreachedAt(now);
        appendHistory(req, HistoryAction.ESCALATED, from, RequestStatus.ESCALATED, actor, "SLA breached; escalated", now);

        return DtoMapper.request(requests.save(req));
    }

    public RequestResponseDto close(String id, String actingUserId) {
        User actor = activeUser(actingUserId);
        if (actor.getRole() != Role.ADMIN) {
            throw new ForbiddenException("Only ADMIN can close requests");
        }

        ApprovalRequest req = loadNonDeleted(id);
        if (req.getStatus() != RequestStatus.APPROVED && req.getStatus() != RequestStatus.REJECTED) {
            throw new BadRequestException("Only APPROVED or REJECTED requests can be closed");
        }

        Instant now = Instant.now();
        RequestStatus from = req.getStatus();
        req.setStatus(RequestStatus.CLOSED);
        req.setClosedAt(now);
        appendHistory(req, HistoryAction.CLOSED, from, RequestStatus.CLOSED, actor, "Request closed", now);

        return DtoMapper.request(requests.save(req));
    }

    public RequestResponseDto archive(String id, String actingUserId) {
        User actor = activeUser(actingUserId);
        if (actor.getRole() != Role.ADMIN) {
            throw new ForbiddenException("Only ADMIN can archive requests");
        }

        ApprovalRequest req = loadNonDeleted(id);
        if (req.getStatus() != RequestStatus.CLOSED) {
            throw new BadRequestException("Only CLOSED requests can be archived");
        }
        if (Boolean.TRUE.equals(req.getArchived())) {
            throw new BadRequestException("Request is already archived");
        }

        Instant now = Instant.now();
        req.setArchived(true);
        req.setArchivedAt(now);
        appendHistory(
                req,
                HistoryAction.ARCHIVED,
                req.getStatus(),
                req.getStatus(),
                actor,
                "Request archived",
                now);

        return DtoMapper.request(requests.save(req));
    }

    public String delete(String id, String actingUserId) {
        User actor = activeUser(actingUserId);
        ApprovalRequest req = loadNonDeleted(id);
        if (actor.getRole() != Role.ADMIN && !isCreator(req, actor)) {
            throw new ForbiddenException("Only the creator or an ADMIN can delete this request");
        }
        if (req.getStatus() != RequestStatus.DRAFT) {
            throw new BadRequestException("Only DRAFT requests can be deleted");
        }

        Instant now = Instant.now();
        req.setDeleted(true);
        req.setDeletedAt(now);
        appendHistory(
                req,
                HistoryAction.DELETED,
                req.getStatus(),
                req.getStatus(),
                actor,
                "Request soft-deleted",
                now);
        requests.save(req);
        return req.getId();
    }

    private RequestResponseDto decide(
            String id, DecisionOutcome outcome, RequestDecisionDto dto, String actingUserId) {
        User actor = activeUser(actingUserId);
        if (actor.getRole() != Role.REVIEWER && actor.getRole() != Role.ADMIN) {
            throw new ForbiddenException("Only REVIEWER or ADMIN can decide requests");
        }

        ApprovalRequest req = loadNonDeleted(id);
        if (req.getStatus() != RequestStatus.PENDING && req.getStatus() != RequestStatus.ESCALATED) {
            throw new BadRequestException("Only PENDING or ESCALATED requests can be decided");
        }

        if (req.getAssignedReviewer() != null
                && req.getAssignedReviewer().getUserId() != null
                && actor.getRole() != Role.ADMIN
                && !Objects.equals(req.getAssignedReviewer().getUserId(), actor.getId())) {
            throw new ForbiddenException("Only the assigned reviewer or an ADMIN can decide this request");
        }

        Instant now = Instant.now();
        RequestStatus from = req.getStatus();
        RequestStatus to = outcome == DecisionOutcome.APPROVED ? RequestStatus.APPROVED : RequestStatus.REJECTED;
        HistoryAction action = outcome == DecisionOutcome.APPROVED ? HistoryAction.APPROVED : HistoryAction.REJECTED;
        String reason = dto != null && dto.reason() != null ? dto.reason().trim() : null;

        req.setStatus(to);
        req.setDecision(new ApprovalRequest.Decision(outcome, actorOf(actor), reason, now));
        appendHistory(req, action, from, to, actor, reason, now);

        return DtoMapper.request(requests.save(req));
    }

    private ApprovalRequest loadNonDeleted(String id) {
        return requests.findById(id)
                .filter(r -> !Boolean.TRUE.equals(r.getDeleted()))
                .orElseThrow(() -> new ResourceNotFoundException("Request not found"));
    }

    private boolean isCreator(ApprovalRequest req, User user) {
        return req.getCreatedBy() != null && Objects.equals(req.getCreatedBy().getUserId(), user.getId());
    }

    private ApprovalRequest.UserSnapshot snapshotOf(User user) {
        return new ApprovalRequest.UserSnapshot(user.getId(), user.getName(), ActorRole.from(user.getRole()));
    }

    private ApprovalRequest.DecisionActor actorOf(User user) {
        return new ApprovalRequest.DecisionActor(user.getId(), user.getName(), ActorRole.from(user.getRole()));
    }

    private void appendHistory(
            ApprovalRequest req,
            HistoryAction action,
            RequestStatus from,
            RequestStatus to,
            User actor,
            String remarks,
            Instant now) {
        if (req.getHistory() == null) {
            req.setHistory(new ArrayList<>());
        }
        req.getHistory().add(new ApprovalRequest.HistoryEntry(
                action, from, to, actorOf(actor), remarks, now));
        req.setUpdatedAt(now);
        req.setVersion(nextVersion(req));
    }

    private long nextVersion(ApprovalRequest req) {
        return (req.getVersion() == null ? 0L : req.getVersion()) + 1;
    }

    private PageResponseDto<RequestResponseDto> paginate(
            List<ApprovalRequest> items, int page, int size) {
        int safePage = Math.max(page, 0);
        int safeSize = Math.min(Math.max(size, 1), 100);

        int fromIndex = Math.min(safePage * safeSize, items.size());
        int toIndex = Math.min(fromIndex + safeSize, items.size());
        List<RequestResponseDto> content = items.subList(fromIndex, toIndex).stream()
                .map(DtoMapper::request)
                .toList();

        int totalPages = items.isEmpty() ? 0 : (int) Math.ceil((double) items.size() / safeSize);
        boolean last = safePage >= Math.max(totalPages - 1, 0);
        return new PageResponseDto<>(content, safePage, safeSize, items.size(), totalPages, last);
    }
}
