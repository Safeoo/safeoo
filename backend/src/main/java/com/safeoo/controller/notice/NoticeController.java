package com.safeoo.controller.notice;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;

import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

import com.safeoo.controller.ApiError;
import com.safeoo.dao.ItemDao.ItemHit;
import com.safeoo.dao.NoticeQueryDao.Filter;
import com.safeoo.domain.InvalidStateTransitionException;
import com.safeoo.domain.notice.CandidateStatus;
import com.safeoo.domain.notice.CandidateStatus.Decision;
import com.safeoo.domain.notice.MatchStatus;
import com.safeoo.service.auth.LoginUser;
import com.safeoo.service.item.ItemSearchService;
import com.safeoo.service.notice.CandidateReviewService;
import com.safeoo.service.notice.CandidateReviewService.AlreadyCandidate;
import com.safeoo.service.notice.CandidateReviewService.UnknownItem;
import com.safeoo.service.notice.NoticeQueryService;
import com.safeoo.service.notice.NoticeQueryService.Candidate;
import com.safeoo.service.notice.NoticeQueryService.CandidateList;
import com.safeoo.service.notice.NoticeQueryService.NoticeDetail;
import com.safeoo.service.notice.NoticeQueryService.NoticeItem;
import com.safeoo.service.notice.NoticeQueryService.Page;

/**
 * 회수 공고 목록·상세(F05-02), 후보 조회·검토(F06-02·F06-04), 수동 검색·추가(F06-05). PROJECT_SPEC §10.2.
 * 역할 검사는 {@code ApiAccessRules}가 한다(조회: 품질관리·관리자, 검토·추가: 품질관리).
 */
@RestController
@RequestMapping("/api")
public class NoticeController {

    private static final ZoneId KST = ZoneId.of("Asia/Seoul");
    private static final int COMMENT_MAX = 500;

    private final NoticeQueryService queryService;
    private final CandidateReviewService reviewService;
    private final ItemSearchService itemSearch;

    public NoticeController(NoticeQueryService queryService, CandidateReviewService reviewService,
                            ItemSearchService itemSearch) {
        this.queryService = queryService;
        this.reviewService = reviewService;
        this.itemSearch = itemSearch;
    }

    /**
     * @param from 식약처 등록일 시작(포함)
     * @param to 식약처 등록일 끝(포함)
     * @param firstSeenFrom 최초 수집 시각 시작(포함). 오프셋을 포함한 시각(§10.2)
     * @param firstSeenTo 최초 수집 시각 끝(포함)
     */
    @GetMapping("/notices")
    public Page<NoticeItem> notices(@RequestParam(name = "matchStatus", required = false) MatchStatus matchStatus,
                                    @RequestParam(name = "from", required = false)
                                    @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                    @RequestParam(name = "to", required = false)
                                    @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                                    @RequestParam(name = "firstSeenFrom", required = false) String firstSeenFrom,
                                    @RequestParam(name = "firstSeenTo", required = false) String firstSeenTo,
                                    @RequestParam(name = "candidateStatus", required = false)
                                    CandidateStatus candidateStatus,
                                    @RequestParam(name = "page", defaultValue = "0") int page,
                                    @RequestParam(name = "size", defaultValue = "50") int size) {
        validatePage(page, size);
        validateYear("from", from);
        validateYear("to", to);
        if (from != null && to != null && from.isAfter(to)) {
            throw new InvalidParameter("to", "종료일은 시작일과 같거나 이후여야 합니다.");
        }
        LocalDateTime seenFrom = kstTime("firstSeenFrom", firstSeenFrom);
        LocalDateTime seenTo = kstTime("firstSeenTo", firstSeenTo);
        if (seenFrom != null && seenTo != null && seenFrom.isAfter(seenTo)) {
            throw new InvalidParameter("firstSeenTo", "종료 시각은 시작 시각과 같거나 이후여야 합니다.");
        }
        Filter filter = new Filter(matchStatus == null ? null : matchStatus.name(),
                from == null ? null : from.atStartOfDay(), to == null ? null : to.plusDays(1).atStartOfDay(),
                seenFrom, seenTo, candidateStatus == null ? null : candidateStatus.name());
        return queryService.notices(filter, page, size);
    }

    @GetMapping("/notices/{id}")
    public NoticeDetail notice(@PathVariable("id") long id) {
        return queryService.notice(id).orElseThrow(() -> new NotFound("공고를 찾을 수 없습니다."));
    }

    @GetMapping("/notices/{id}/candidates")
    public CandidateList candidates(@PathVariable("id") long id) {
        return queryService.candidates(id).orElseThrow(() -> new NotFound("공고를 찾을 수 없습니다."));
    }

    /** 후보 채택·기각(F06-04). 성공하면 바뀐 후보를 돌려준다(§10.1) */
    @PostMapping("/candidates/{id}/review")
    public Candidate review(@PathVariable("id") long id, @RequestBody ReviewRequest request,
                            @AuthenticationPrincipal LoginUser user) {
        Decision decision = parseDecision(request.decision());
        if (request.comment() != null && request.comment().length() > COMMENT_MAX) {
            throw new InvalidParameter("comment", COMMENT_MAX + "자 이하로 입력하세요.");
        }
        return reviewService.review(id, decision, request.comment(), user);
    }

    /** 수동 검색으로 고른 품목을 후보로 추가(F06-05) */
    @PostMapping("/notices/{id}/candidates")
    @ResponseStatus(HttpStatus.CREATED)
    public Candidate addCandidate(@PathVariable("id") long id, @RequestBody ManualCandidateRequest request,
                                  @AuthenticationPrincipal LoginUser user) {
        if (request.itemCode() == null || request.itemCode().isBlank()) {
            throw new InvalidParameter("itemCode", "필수 입력입니다.");
        }
        return reviewService.addManual(id, request.itemCode(), user);
    }

    /**
     * 품목 수동 검색(F06-05). AI Tool과 같은 검색(이름 부분 일치 + 유사도)이다. 유형을 비우면 완제품·원재료를 모두 찾는다.
     *
     * @param type {@code PRODUCT} 또는 {@code MATERIAL}
     */
    @GetMapping("/items/search")
    public ItemSearchResult searchItems(@RequestParam(name = "q", required = false) String q,
                                        @RequestParam(name = "type", required = false) String type) {
        if (q == null || q.isBlank()) {
            throw new InvalidParameter("q", "검색어를 입력하세요.");
        }
        if (type != null && !type.isBlank() && !"PRODUCT".equals(type) && !"MATERIAL".equals(type)) {
            throw new InvalidParameter("type", "PRODUCT 또는 MATERIAL을 입력하세요.");
        }
        List<ItemHit> hits = new ArrayList<>();
        if (type == null || type.isBlank() || "PRODUCT".equals(type)) {
            hits.addAll(itemSearch.searchProducts(q));
        }
        if (type == null || type.isBlank() || "MATERIAL".equals(type)) {
            hits.addAll(itemSearch.searchMaterials(q, null));
        }
        return new ItemSearchResult(hits);
    }

    public record ReviewRequest(String decision, String comment) {
    }

    public record ManualCandidateRequest(String itemCode) {
    }

    public record ItemSearchResult(List<ItemHit> content) {
    }

    private static Decision parseDecision(String value) {
        if (value != null) {
            for (Decision d : Decision.values()) {
                if (d.name().equals(value)) {
                    return d;
                }
            }
        }
        throw new InvalidParameter("decision", "ACCEPT 또는 REJECT를 입력하세요.");
    }

    /** 오프셋을 포함한 시각을 KST 시각으로. URL에서 오프셋의 '+'가 공백으로 바뀌어 와도 읽는다 */
    private static LocalDateTime kstTime(String field, String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return OffsetDateTime.parse(value.trim().replace(' ', '+')).atZoneSameInstant(KST).toLocalDateTime();
        } catch (DateTimeParseException e) {
            throw new InvalidParameter(field, "오프셋을 포함한 시각을 입력하세요. 예: 2026-12-15T00:00+09:00");
        }
    }

    private static void validateYear(String field, LocalDate value) {
        if (value != null && (value.getYear() < 1 || value.getYear() > 9999)) {
            throw new InvalidParameter(field, "연도는 0001 이상 9999 이하여야 합니다.");
        }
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

    @ExceptionHandler(UnknownItem.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    ApiError unknownItem(UnknownItem e) {
        return validationError("itemCode", e.getMessage());
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    ApiError typeMismatch(MethodArgumentTypeMismatchException e) {
        return validationError(e.getName(), "입력 형식을 확인하세요.");
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    ApiError unreadable(HttpMessageNotReadableException e) {
        return ApiError.of("VALIDATION_FAILED", "요청 본문을 읽을 수 없습니다.");
    }

    @ExceptionHandler({NotFound.class, CandidateReviewService.NotFound.class})
    @ResponseStatus(HttpStatus.NOT_FOUND)
    ApiError notFound(RuntimeException e) {
        return ApiError.of("NOT_FOUND", e.getMessage());
    }

    /** 이미 검토된 후보, 이미 후보인 품목. 화면은 후보 목록을 다시 읽는다(§10.1 409 표) */
    @ExceptionHandler(InvalidStateTransitionException.class)
    @ResponseStatus(HttpStatus.CONFLICT)
    ApiError invalidState(InvalidStateTransitionException e) {
        return ApiError.of("INVALID_STATE", "이미 검토된 후보입니다. 최신 상태를 다시 확인하세요.");
    }

    @ExceptionHandler(AlreadyCandidate.class)
    @ResponseStatus(HttpStatus.CONFLICT)
    ApiError alreadyCandidate(AlreadyCandidate e) {
        return ApiError.of("INVALID_STATE", e.getMessage());
    }

    private static ApiError validationError(String field, String message) {
        return ApiError.of("VALIDATION_FAILED", "입력을 확인하세요.", List.of(new ApiError.Detail(field, message)));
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
