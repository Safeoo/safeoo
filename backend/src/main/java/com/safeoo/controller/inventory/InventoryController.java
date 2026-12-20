package com.safeoo.controller.inventory;

import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

import com.safeoo.dao.inventory.InventoryMapper.Filter;
import com.safeoo.dao.inventory.InventoryMapper.LotBalance;
import com.safeoo.service.inventory.InventoryQueryService;
import com.safeoo.service.inventory.InventoryQueryService.Movement;
import com.safeoo.service.inventory.InventoryQueryService.Page;
import com.safeoo.service.inventory.InventoryQueryService.Summary;
import com.safeoo.service.inventory.InventoryQueryService.Transfer;

@RestController
@RequestMapping("/api")
public class InventoryController {
    private final InventoryQueryService service;

    public InventoryController(InventoryQueryService service) {
        this.service = service;
    }

    @GetMapping("/inventory")
    public Page<LotBalance> lots(@RequestParam(name = "siteCode", required = false) String siteCode,
                                 @RequestParam(name = "itemCode", required = false) String itemCode,
                                 @RequestParam(name = "lotNo", required = false) String lotNo,
                                 @RequestParam(name = "includeZero", defaultValue = "false") boolean includeZero,
                                 @RequestParam(name = "page", defaultValue = "0") int page,
                                 @RequestParam(name = "size", defaultValue = "50") int size) {
        validatePage(page, size);
        return service.lots(new Filter(siteCode, itemCode, lotNo, includeZero), page, size);
    }

    @GetMapping("/inventory/summary")
    public Page<Summary> summary(@RequestParam("groupBy") String groupBy,
                                 @RequestParam(name = "siteCode", required = false) String siteCode,
                                 @RequestParam(name = "itemCode", required = false) String itemCode,
                                 @RequestParam(name = "includeZero", defaultValue = "false") boolean includeZero,
                                 @RequestParam(name = "page", defaultValue = "0") int page,
                                 @RequestParam(name = "size", defaultValue = "50") int size) {
        validatePage(page, size);
        if (!"site".equals(groupBy) && !"item".equals(groupBy)) {
            throw new InvalidParameter("groupBy", "site 또는 item을 입력하세요.");
        }
        return service.summary(new Filter(siteCode, itemCode, null, includeZero), "site".equals(groupBy), page, size);
    }

    @GetMapping("/inventory/expiring")
    public Page<LotBalance> expiring(@RequestParam(name = "siteCode", required = false) String siteCode,
                                     @RequestParam(name = "baseDate", required = false)
                                     @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate baseDate,
                                     @RequestParam(name = "days", defaultValue = "30") int days,
                                     @RequestParam(name = "status", defaultValue = "EXPIRING") String status,
                                     @RequestParam(name = "page", defaultValue = "0") int page,
                                     @RequestParam(name = "size", defaultValue = "50") int size) {
        validatePage(page, size);
        if (days < 0) {
            throw new InvalidParameter("days", "0 이상이어야 합니다.");
        }
        if (!"EXPIRING".equals(status) && !"EXPIRED".equals(status)) {
            throw new InvalidParameter("status", "EXPIRING 또는 EXPIRED를 입력하세요.");
        }
        if (baseDate != null && (baseDate.getYear() < 1 || baseDate.getYear() > 9999)) {
            throw new InvalidParameter("baseDate", "연도는 0001 이상 9999 이하여야 합니다.");
        }
        return service.byExpiry(siteCode, baseDate, days, "EXPIRED".equals(status), page, size);
    }

    @GetMapping("/inventory/movements")
    public Page<Movement> movements(@RequestParam(name = "siteCode", required = false) String siteCode,
                                     @RequestParam(name = "lotNo", required = false) String lotNo,
                                     @RequestParam(name = "from", required = false)
                                     @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                     @RequestParam(name = "to", required = false)
                                     @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                                     @RequestParam(name = "page", defaultValue = "0") int page,
                                     @RequestParam(name = "size", defaultValue = "50") int size) {
        validatePage(page, size);
        validateDate("from", from);
        validateDate("to", to);
        if (from != null && to != null && from.isAfter(to)) {
            throw new InvalidParameter("to", "종료일은 시작일과 같거나 이후여야 합니다.");
        }
        return service.movements(siteCode, lotNo, from, to, page, size);
    }

    @GetMapping("/transfers")
    public Page<Transfer> transfers(@RequestParam(name = "status", defaultValue = "MISMATCH,OVERDUE") String status,
                                    @RequestParam(name = "siteCode", required = false) String siteCode,
                                    @RequestParam(name = "page", defaultValue = "0") int page,
                                    @RequestParam(name = "size", defaultValue = "50") int size) {
        validatePage(page, size);
        var statuses = Arrays.stream(status.split(",", -1)).map(String::trim).distinct().toList();
        if (statuses.stream().anyMatch(value -> !"MISMATCH".equals(value) && !"OVERDUE".equals(value))) {
            throw new InvalidParameter("status", "MISMATCH 또는 OVERDUE를 입력하세요.");
        }
        return service.transfers(siteCode, statuses, page, size);
    }

    private static void validateDate(String field, LocalDate value) {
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
    ErrorBody invalidParameter(InvalidParameter error) {
        return validationError(error.field, error.getMessage());
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    ErrorBody typeMismatch(MethodArgumentTypeMismatchException error) {
        return validationError(error.getName(), "입력 형식을 확인하세요.");
    }

    @ExceptionHandler(MissingServletRequestParameterException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    ErrorBody missingParameter(MissingServletRequestParameterException error) {
        return validationError(error.getParameterName(), "필수 입력입니다.");
    }

    private static ErrorBody validationError(String field, String message) {
        return new ErrorBody("VALIDATION_FAILED", "조회 조건을 확인하세요.",
                List.of(new Detail(field, message)), UUID.randomUUID().toString());
    }

    record ErrorBody(String code, String message, List<Detail> details, String traceId) {}
    record Detail(String field, String message) {}

    private static class InvalidParameter extends RuntimeException {
        private final String field;

        InvalidParameter(String field, String message) {
            super(message);
            this.field = field;
        }
    }
}
