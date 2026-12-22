package com.safeoo.controller.trace;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.ResponseBody;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.safeoo.service.trace.TraceQueryService;
import com.safeoo.service.trace.TraceQueryService.Delivery;
import com.safeoo.service.trace.TraceQueryService.Page;
import com.safeoo.service.trace.TraceQueryService.Trace;

@RestController
@RequestMapping("/api/trace")
public class TraceController {
    private final TraceQueryService service;

    public TraceController(TraceQueryService service) {
        this.service = service;
    }

    @GetMapping("/lots/{lotNo}")
    public List<Trace> lots(@PathVariable String lotNo, @RequestParam(required = false) String itemCode,
                            @RequestParam(defaultValue = "backward") String direction) {
        if (!"backward".equals(direction) && !"forward".equals(direction)) {
            throw new InvalidParameter("direction");
        }
        return service.trace(lotNo, itemCode, direction);
    }

    @GetMapping("/deliveries")
    public Page<Delivery> deliveries(@RequestParam(required = false) String customerCode,
                                     @RequestParam(required = false) String lotNo,
                                     @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                     @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                                     @RequestParam(defaultValue = "0") int page,
                                     @RequestParam(defaultValue = "50") int size) {
        if (page < 0 || size < 1 || size > 200 || (from != null && to != null && from.isAfter(to))) {
            throw new InvalidParameter("page, size, from, to");
        }
        return service.deliveries(customerCode, lotNo, from, to, page, size);
    }

    @ExceptionHandler(InvalidParameter.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    ErrorBody invalidParameter(InvalidParameter error) {
        return new ErrorBody("VALIDATION_FAILED", "조회 조건을 확인하세요.",
                List.of(new Detail(error.field, error.getMessage())), UUID.randomUUID().toString());
    }

    @ExceptionHandler(org.springframework.web.method.annotation.MethodArgumentTypeMismatchException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    ErrorBody typeMismatch(org.springframework.web.method.annotation.MethodArgumentTypeMismatchException error) {
        return new ErrorBody("VALIDATION_FAILED", "조회 조건을 확인하세요.",
                List.of(new Detail(error.getName(), "입력 형식을 확인하세요.")), UUID.randomUUID().toString());
    }

    @ResponseStatus(HttpStatus.BAD_REQUEST)
    static class InvalidParameter extends RuntimeException {
        private final String field;
        InvalidParameter(String message) { super("유효하지 않은 값입니다."); this.field = message; }
    }

    record ErrorBody(String code, String message, List<Detail> details, String traceId) {}
    record Detail(String field, String message) {}
}
