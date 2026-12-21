package com.safeoo.controller.report;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;

import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

import com.safeoo.controller.ApiError;
import com.safeoo.dao.ReportDao.ReportRow;
import com.safeoo.service.report.ReportService;
import com.safeoo.service.report.ReportService.NotDownloadable;
import com.safeoo.service.report.ReportService.Page;
import com.safeoo.service.report.ReportService.ReportView;

/** 보고서 목록·다운로드 (F09-02, PROJECT_SPEC §10.2). 품질관리 담당자·관리자만 부를 수 있다({@code ApiAccessRules}). */
@RestController
@RequestMapping("/api/reports")
public class ReportController {

    private final ReportService service;

    public ReportController(ReportService service) {
        this.service = service;
    }

    /** @param from·to 보고서 일자(양 끝 포함) */
    @GetMapping
    public Page<ReportView> reports(@RequestParam(name = "from", required = false)
                                    @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                    @RequestParam(name = "to", required = false)
                                    @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                                    @RequestParam(name = "page", defaultValue = "0") int page,
                                    @RequestParam(name = "size", defaultValue = "50") int size) {
        if (page < 0) {
            throw new InvalidParameter("page", "0 이상이어야 합니다.");
        }
        if (size < 1 || size > 200) {
            throw new InvalidParameter("size", "1 이상 200 이하여야 합니다.");
        }
        if (from != null && to != null && from.isAfter(to)) {
            throw new InvalidParameter("to", "종료일은 시작일과 같거나 이후여야 합니다.");
        }
        return service.reports(from, to, page, size);
    }

    /** PDF 파일. 성공하면 {@code application/pdf}와 파일 이름, 실패하면 공통 JSON 오류(§10.1) */
    @GetMapping("/{id}/file")
    public ResponseEntity<Resource> file(@PathVariable("id") long id) {
        ReportRow report = service.report(id).orElseThrow(() -> new NotFound("보고서를 찾을 수 없습니다."));
        Path path = service.file(report);
        return ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_PDF)
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment()
                        .filename(ReportService.fileName(report), StandardCharsets.UTF_8).build().toString())
                .body(new FileSystemResource(path));
    }

    @ExceptionHandler(InvalidParameter.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    ApiError invalidParameter(InvalidParameter e) {
        return ApiError.of("VALIDATION_FAILED", "조회 조건을 확인하세요.", List.of(new ApiError.Detail(e.field, e.getMessage())));
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    ApiError typeMismatch(MethodArgumentTypeMismatchException e) {
        return ApiError.of("VALIDATION_FAILED", "조회 조건을 확인하세요.",
                List.of(new ApiError.Detail(e.getName(), "입력 형식을 확인하세요.")));
    }

    @ExceptionHandler(NotFound.class)
    @ResponseStatus(HttpStatus.NOT_FOUND)
    ApiError notFound(NotFound e) {
        return ApiError.of("NOT_FOUND", e.getMessage());
    }

    /** 생성 실패는 409(내려받을 수 없는 상태), 파일이 없으면 404 */
    @ExceptionHandler(NotDownloadable.class)
    ResponseEntity<ApiError> notDownloadable(NotDownloadable e) {
        return e.generationFailed()
                ? ResponseEntity.status(HttpStatus.CONFLICT).body(ApiError.of("INVALID_STATE", e.getMessage()))
                : ResponseEntity.status(HttpStatus.NOT_FOUND).body(ApiError.of("NOT_FOUND", e.getMessage()));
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
