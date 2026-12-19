package com.safeoo.controller.ops;

import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

import com.safeoo.controller.ApiError;
import com.safeoo.dao.ops.OpsHistoryMapper.ErrorRow;
import com.safeoo.domain.ingest.IngestErrorStatus;
import com.safeoo.domain.ingest.IngestFileStatus;
import com.safeoo.service.ops.OpsHistoryService;
import com.safeoo.service.ops.OpsHistoryService.IngestFileView;
import com.safeoo.service.ops.OpsHistoryService.JobDetail;
import com.safeoo.service.ops.OpsHistoryService.JobRun;
import com.safeoo.service.ops.OpsHistoryService.Page;

/** 배치 실행 이력·파일 상태·오류 행 조회 (F07-02, PROJECT_SPEC §10.2). 관리자만 부를 수 있다(ApiAccessRules). */
@RestController
@RequestMapping("/api/ops")
public class OpsHistoryController {

    private final OpsHistoryService service;

    public OpsHistoryController(OpsHistoryService service) {
        this.service = service;
    }

    @GetMapping("/jobs")
    public Page<JobRun> jobs(@RequestParam(name = "name", required = false) String name,
                             @RequestParam(name = "page", defaultValue = "0") int page,
                             @RequestParam(name = "size", defaultValue = "50") int size) {
        validatePage(page, size);
        return service.jobs(name == null || name.isBlank() ? null : name, page, size);
    }

    @GetMapping("/jobs/{executionId}")
    public JobDetail job(@PathVariable("executionId") long executionId) {
        return service.job(executionId).orElseThrow(() -> new NotFound("실행 이력을 찾을 수 없습니다."));
    }

    @GetMapping("/files")
    public Page<IngestFileView> files(@RequestParam(name = "status", required = false) IngestFileStatus status,
                                      @RequestParam(name = "jobExecutionId", required = false) Long jobExecutionId,
                                      @RequestParam(name = "page", defaultValue = "0") int page,
                                      @RequestParam(name = "size", defaultValue = "50") int size) {
        validatePage(page, size);
        return service.files(status, jobExecutionId, page, size);
    }

    @GetMapping("/files/{fileId}")
    public IngestFileView file(@PathVariable("fileId") long fileId) {
        return service.file(fileId).orElseThrow(() -> new NotFound("파일을 찾을 수 없습니다."));
    }

    @GetMapping("/errors")
    public Page<ErrorRow> errors(@RequestParam(name = "fileId", required = false) Long fileId,
                                 @RequestParam(name = "status", required = false) IngestErrorStatus status,
                                 @RequestParam(name = "page", defaultValue = "0") int page,
                                 @RequestParam(name = "size", defaultValue = "50") int size) {
        validatePage(page, size);
        return service.errors(fileId, status, page, size);
    }

    private static void validatePage(int page, int size) {
        if (page < 0) {
            throw new InvalidParameter("page", "0 이상이어야 합니다.");
        }
        if (size < 1 || size > 200) {
            throw new InvalidParameter("size", "1 이상 200 이하여야 합니다.");
        }
    }

    @ExceptionHandler(InvalidParameter.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    ApiError invalidParameter(InvalidParameter e) {
        return validationError(e.field, e.getMessage());
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    ApiError typeMismatch(MethodArgumentTypeMismatchException e) {
        return validationError(e.getName(), "입력 형식을 확인하세요.");
    }

    @ExceptionHandler(NotFound.class)
    @ResponseStatus(HttpStatus.NOT_FOUND)
    ApiError notFound(NotFound e) {
        return ApiError.of("NOT_FOUND", e.getMessage());
    }

    private static ApiError validationError(String field, String message) {
        return ApiError.of("VALIDATION_FAILED", "조회 조건을 확인하세요.",
                List.of(new ApiError.Detail(field, message)));
    }

    private static class InvalidParameter extends RuntimeException {
        private final String field;

        InvalidParameter(String field, String message) {
            super(message);
            this.field = field;
        }
    }

    private static class NotFound extends RuntimeException {
        NotFound(String message) {
            super(message);
        }
    }
}
