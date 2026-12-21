package com.safeoo.controller.ops;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import com.safeoo.service.auth.LoginUser;
import com.safeoo.service.ops.OpsDashboardService;
import com.safeoo.service.ops.OpsDashboardService.Dashboard;

/** 대시보드 카드 (F07-01, PROJECT_SPEC §10.2). 로그인하면 누구나 부를 수 있고, 역할에 허용된 카드만 돌려준다(§9.1). */
@RestController
public class OpsDashboardController {

    private final OpsDashboardService service;

    public OpsDashboardController(OpsDashboardService service) {
        this.service = service;
    }

    @GetMapping("/api/ops/dashboard")
    public Dashboard dashboard(@AuthenticationPrincipal LoginUser user) {
        return service.dashboard(user == null ? null : user.role());
    }
}
