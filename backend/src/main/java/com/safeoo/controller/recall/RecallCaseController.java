package com.safeoo.controller.recall;

import java.math.BigDecimal;
import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.http.converter.HttpMessageNotReadableException;

import com.safeoo.controller.ApiError;
import com.safeoo.domain.recall.RecallCaseStatus;
import com.safeoo.service.auth.LoginUser;
import com.safeoo.service.recall.BlockRequestService;
import com.safeoo.service.recall.RecallCaseService;
import com.safeoo.service.recall.RecallCaseService.CaseId;
import com.safeoo.service.recall.RecallCaseService.Detail;
import com.safeoo.service.recall.RecallCaseService.Problem;

@RestController
@RequestMapping("/api/recalls")
public class RecallCaseController {
    private final RecallCaseService service;
    private final BlockRequestService blocks;

    public RecallCaseController(RecallCaseService service, BlockRequestService blocks) {
        this.service = service;
        this.blocks = blocks;
    }

    public record RegisterRequest(long noticeId, List<Long> candidateIds) {}
    public record LotsRequest(List<Long> lotIds) {}
    public record StatusRequest(RecallCaseStatus status) {}
    public record ConfirmRequest(BigDecimal confirmedReturnedQty) {}
    public record BlockRequest(List<String> siteCodes) {}

    @PostMapping
    public ResponseEntity<CaseId> register(@RequestBody RegisterRequest request,
                                           @AuthenticationPrincipal LoginUser user) {
        if (request.noticeId() < 1) throw Problem.validation("noticeId", "공고 ID를 입력하세요.");
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(service.register(request.noticeId(), request.candidateIds(), user.userId()));
    }

    @GetMapping
    public RecallCaseService.Page<?> list(@RequestParam(defaultValue = "0") int page,
                                           @RequestParam(defaultValue = "50") int size) {
        if (page < 0 || size < 1 || size > 200) throw Problem.validation("page, size", "페이지와 크기를 확인하세요.");
        return service.list(page, size);
    }

    @GetMapping("/{caseId}")
    public Detail detail(@PathVariable long caseId) { return service.detail(caseId); }

    @PutMapping("/{caseId}/lots")
    public Detail selectLots(@PathVariable long caseId, @RequestBody LotsRequest request) {
        return service.selectLots(caseId, request.lotIds());
    }

    @PatchMapping("/{caseId}/status")
    public Detail changeStatus(@PathVariable long caseId, @RequestBody StatusRequest request) {
        return service.changeStatus(caseId, request.status());
    }

    @PatchMapping("/{caseId}/targets/{targetId}")
    public Detail confirmReturned(@PathVariable long caseId, @PathVariable long targetId,
                                  @RequestBody ConfirmRequest request) {
        return service.confirmReturned(caseId, targetId, request.confirmedReturnedQty());
    }

    @PostMapping("/{caseId}/targets/refresh")
    public Detail refreshTargets(@PathVariable long caseId) {
        return service.refreshTargets(caseId);
    }

    @PostMapping("/{caseId}/block-requests")
    public Detail block(@PathVariable long caseId, @RequestBody BlockRequest request) {
        blocks.request(caseId, request.siteCodes());
        return service.detail(caseId);
    }

    @ExceptionHandler(Problem.class)
    public ResponseEntity<ApiError> problem(Problem error) {
        HttpStatus status = switch (error.code()) {
            case "NOT_FOUND" -> HttpStatus.NOT_FOUND;
            case "INVALID_STATE" -> HttpStatus.CONFLICT;
            default -> HttpStatus.BAD_REQUEST;
        };
        List<ApiError.Detail> details = error.field() == null ? List.of()
                : List.of(new ApiError.Detail(error.field(), error.getMessage()));
        return ResponseEntity.status(status).body(ApiError.of(error.code(), error.getMessage(), details));
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<ApiError> typeMismatch(MethodArgumentTypeMismatchException error) {
        return ResponseEntity.badRequest().body(ApiError.of("VALIDATION_FAILED", "입력 형식을 확인하세요.",
                List.of(new ApiError.Detail(error.getName(), "입력 형식을 확인하세요."))));
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ApiError> invalidBody() {
        return ResponseEntity.badRequest().body(ApiError.of("VALIDATION_FAILED", "요청 본문을 확인하세요."));
    }
}
