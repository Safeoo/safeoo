package com.safeoo.config;

import static com.safeoo.domain.auth.Role.ADMIN;
import static com.safeoo.domain.auth.Role.INVENTORY_MANAGER;
import static com.safeoo.domain.auth.Role.QUALITY_MANAGER;

import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AuthorizeHttpRequestsConfigurer;

/**
 * API별 접근 권한 (PROJECT_SPEC §3.2 역할표, §10.2 엔드포인트 표의 "권한" 열).
 *
 * <p>새 API를 만들면 여기에 한 줄 추가한다. 목록에 없는 {@code /api/**}는 누구도 호출할 수 없다(403).
 * 화면 메뉴·버튼을 숨기는 것과 별개로 서버에서 다시 검사한다.
 */
final class ApiAccessRules {

    private static final String INV = INVENTORY_MANAGER.name();
    private static final String QA = QUALITY_MANAGER.name();
    private static final String ADM = ADMIN.name();

    private ApiAccessRules() {
    }

    static void apply(
            AuthorizeHttpRequestsConfigurer<HttpSecurity>.AuthorizationManagerRequestMatcherRegistry auth) {
        // F08 인증
        auth.requestMatchers(HttpMethod.GET, "/api/auth/csrf").permitAll()
            .requestMatchers(HttpMethod.POST, "/api/auth/login").permitAll()
            .requestMatchers(HttpMethod.POST, "/api/auth/logout").authenticated()
            .requestMatchers(HttpMethod.GET, "/api/auth/me").authenticated()

            // F03 재고
            .requestMatchers(HttpMethod.GET, "/api/inventory", "/api/inventory/summary").hasAnyRole(INV, QA, ADM)
            .requestMatchers(HttpMethod.GET, "/api/inventory/expiring").hasAnyRole(INV, ADM)
            .requestMatchers(HttpMethod.GET, "/api/inventory/movements").hasRole(INV)
            .requestMatchers(HttpMethod.GET, "/api/transfers").hasAnyRole(INV, ADM)
            .requestMatchers(HttpMethod.GET, "/api/freshness").authenticated()

            // F04 추적
            .requestMatchers(HttpMethod.GET, "/api/trace/lots/*", "/api/trace/deliveries").hasAnyRole(INV, QA, ADM)

            // F05·F06 공고·후보
            .requestMatchers(HttpMethod.GET, "/api/notices", "/api/notices/*", "/api/notices/*/candidates")
                .hasAnyRole(QA, ADM)
            .requestMatchers(HttpMethod.POST, "/api/candidates/*/review").hasRole(QA)
            .requestMatchers(HttpMethod.POST, "/api/notices/*/candidates").hasRole(QA)
            .requestMatchers(HttpMethod.GET, "/api/items/search").hasAnyRole(QA, ADM)
            .requestMatchers(HttpMethod.POST, "/api/notices/*/ai-analysis").hasRole(QA)

            // F05 회수 건
            .requestMatchers(HttpMethod.GET, "/api/recalls", "/api/recalls/*").hasAnyRole(QA, ADM)
            .requestMatchers(HttpMethod.POST, "/api/recalls", "/api/recalls/*/block-requests",
                    "/api/recalls/*/targets/refresh").hasRole(QA)
            .requestMatchers(HttpMethod.PUT, "/api/recalls/*/lots").hasRole(QA)
            .requestMatchers(HttpMethod.PATCH, "/api/recalls/*/status", "/api/recalls/*/targets/*").hasRole(QA)

            // F09 보고서
            .requestMatchers(HttpMethod.GET, "/api/reports", "/api/reports/*/file").hasAnyRole(QA, ADM)

            // F07 대시보드(역할별 필드는 API가 나눈다)·운영
            .requestMatchers(HttpMethod.GET, "/api/ops/dashboard").authenticated()
            .requestMatchers("/api/ops/**").hasRole(ADM)

            // 위 목록에 없는 API는 막는다
            .requestMatchers("/api/**").denyAll()

            // 화면(Vue 빌드 결과)·정적 파일·health
            .anyRequest().permitAll();
    }
}
