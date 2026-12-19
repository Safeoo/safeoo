package com.safeoo.controller.inventory;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import com.safeoo.service.inventory.FreshnessService;
import com.safeoo.service.inventory.FreshnessService.FreshnessResponse;

@RestController
public class FreshnessController {
    private final FreshnessService service;

    public FreshnessController(FreshnessService service) {
        this.service = service;
    }

    @GetMapping("/api/freshness")
    public FreshnessResponse freshness() {
        return service.read();
    }
}
