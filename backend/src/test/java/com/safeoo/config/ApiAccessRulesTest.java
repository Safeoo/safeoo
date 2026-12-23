package com.safeoo.config;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpMethod;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import com.safeoo.dao.AppUserDao;
import com.safeoo.domain.auth.Role;
import com.safeoo.service.auth.AppUserDetailsService;
import com.safeoo.service.auth.LoginUser;

/**
 * 권한 매트릭스 (F08-02 인수 조건 "매트릭스 전 항목 테스트").
 * 기대값은 구현이 아니라 PROJECT_SPEC §10.2 엔드포인트 표의 "권한" 열에서 옮겼다.
 * 보안 필터만 보면 되므로 컨트롤러는 띄우지 않는다(새 컨트롤러가 생겨도 이 테스트는 바뀌지 않는다). 통과한 요청은 404가 나오며, 여기서는 401·403이 아닌지(보안 필터를 통과했는지)만 본다.
 */
@WebMvcTest(ApiAccessRulesTest.NoController.class)
@Import({SecurityConfig.class, AppUserDetailsService.class})
class ApiAccessRulesTest {

    /** 어떤 컨트롤러에도 해당하지 않는 표시용 클래스 */
    static class NoController {
    }

    private static final Set<Role> ALL = Set.of(Role.values());
    private static final Set<Role> INV_QA_ADM = ALL;
    private static final Set<Role> INV_ADM = Set.of(Role.INVENTORY_MANAGER, Role.ADMIN);
    private static final Set<Role> INV = Set.of(Role.INVENTORY_MANAGER);
    private static final Set<Role> QA_ADM = Set.of(Role.QUALITY_MANAGER, Role.ADMIN);
    private static final Set<Role> QA = Set.of(Role.QUALITY_MANAGER);
    private static final Set<Role> ADM = Set.of(Role.ADMIN);

    @Autowired
    MockMvc mockMvc;

    @MockitoBean
    AppUserDao appUserDao;

    /** §10.2 표. 공개 API는 따로 본다. "인증"은 세 역할 모두 허용. */
    static Stream<Arguments> protectedApis() {
        return Stream.of(
            api(HttpMethod.POST, "/api/auth/logout", ALL),
            api(HttpMethod.GET, "/api/auth/me", ALL),
            api(HttpMethod.GET, "/api/inventory", INV_QA_ADM),
            api(HttpMethod.GET, "/api/inventory/summary", INV_QA_ADM),
            api(HttpMethod.GET, "/api/inventory/expiring", INV_ADM),
            api(HttpMethod.GET, "/api/inventory/movements", INV),
            api(HttpMethod.GET, "/api/transfers", INV_ADM),
            api(HttpMethod.GET, "/api/freshness", ALL),
            api(HttpMethod.GET, "/api/trace/lots/P0123-20261214-01", INV_QA_ADM),
            api(HttpMethod.GET, "/api/trace/deliveries", INV_QA_ADM),
            api(HttpMethod.GET, "/api/notices", QA_ADM),
            api(HttpMethod.GET, "/api/notices/31", QA_ADM),
            api(HttpMethod.GET, "/api/notices/31/candidates", QA_ADM),
            api(HttpMethod.POST, "/api/candidates/88/review", QA),
            api(HttpMethod.POST, "/api/notices/31/candidates", QA),
            api(HttpMethod.GET, "/api/items/search", QA_ADM),
            api(HttpMethod.POST, "/api/notices/31/ai-analysis", QA),
            api(HttpMethod.POST, "/api/recalls", QA),
            api(HttpMethod.GET, "/api/recalls", QA_ADM),
            api(HttpMethod.GET, "/api/recalls/7", QA_ADM),
            api(HttpMethod.PUT, "/api/recalls/7/lots", QA),
            api(HttpMethod.PATCH, "/api/recalls/7/status", QA),
            api(HttpMethod.PATCH, "/api/recalls/7/targets/5", QA),
            api(HttpMethod.POST, "/api/recalls/7/targets/refresh", QA),
            api(HttpMethod.POST, "/api/recalls/7/block-requests", QA),
            api(HttpMethod.GET, "/api/reports", QA_ADM),
            api(HttpMethod.GET, "/api/reports/3/file", QA_ADM),
            api(HttpMethod.GET, "/api/ops/dashboard", ALL),
            api(HttpMethod.GET, "/api/ops/jobs", ADM),
            api(HttpMethod.GET, "/api/ops/files", ADM),
            api(HttpMethod.GET, "/api/ops/errors", ADM),
            api(HttpMethod.GET, "/api/ops/jobs/12", ADM),
            api(HttpMethod.GET, "/api/ops/files/4", ADM),
            api(HttpMethod.POST, "/api/ops/jobs/transactionIngestJob/run", ADM),
            api(HttpMethod.POST, "/api/ops/errors/reprocess", ADM));
    }

    static Stream<Arguments> protectedApiByRole() {
        List<Arguments> cases = new ArrayList<>();
        protectedApis().forEach(a -> {
            for (Role role : Role.values()) {
                Object[] args = a.get();
                cases.add(Arguments.of(args[0], args[1], role, ((Set<?>) args[2]).contains(role)));
            }
        });
        return cases.stream();
    }

    private static Arguments api(HttpMethod method, String path, Set<Role> allowed) {
        return Arguments.of(method, path, allowed);
    }

    @ParameterizedTest(name = "{0} {1} / {2} → 허용 {3}")
    @MethodSource("protectedApiByRole")
    @DisplayName("역할별로 §10.2 표에서 허용된 API만 통과하고 나머지는 403 FORBIDDEN이다")
    void protectedApi_byRole_matchesSpecTable(HttpMethod method, String path, Role role, boolean allowed)
            throws Exception {
        var result = mockMvc.perform(withCsrf(method, request(method, path)).with(user(loginUser(role))))
            .andReturn();

        int status = result.getResponse().getStatus();
        if (allowed) {
            assertThat(status).as("허용된 역할은 보안 필터를 통과한다").isNotIn(401, 403);
        } else {
            assertThat(status).isEqualTo(403);
            assertThat(result.getResponse().getContentAsString()).contains("\"code\":\"FORBIDDEN\"");
        }
    }

    @ParameterizedTest(name = "{0} {1}")
    @MethodSource("protectedApis")
    @DisplayName("로그인하지 않으면 보호된 API는 모두 401 AUTH_REQUIRED다")
    void protectedApi_anonymous_returns401(HttpMethod method, String path, Set<Role> allowed) throws Exception {
        mockMvc.perform(withCsrf(method, request(method, path)))
            .andExpect(status().isUnauthorized())
            .andExpect(jsonPath("$.code").value("AUTH_REQUIRED"))
            .andExpect(jsonPath("$.traceId").isNotEmpty());
    }

    @Test
    @DisplayName("CSRF 토큰 발급과 로그인은 로그인하지 않아도 호출할 수 있다")
    void publicApis_anonymous_pass() throws Exception {
        int csrf = mockMvc.perform(request(HttpMethod.GET, "/api/auth/csrf")).andReturn().getResponse().getStatus();
        int login = mockMvc.perform(request(HttpMethod.POST, "/api/auth/login").with(csrf()))
            .andReturn().getResponse().getStatus();

        assertThat(csrf).isNotIn(401, 403);
        assertThat(login).isNotIn(401, 403);
    }

    @Test
    @DisplayName("권한표에 없는 API는 관리자도 403이다")
    void unlistedApi_admin_returns403() throws Exception {
        mockMvc.perform(request(HttpMethod.GET, "/api/unlisted").with(user(loginUser(Role.ADMIN))))
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    }

    @Test
    @DisplayName("화면 주소는 로그인하지 않아도 막지 않는다(로그인 이동은 화면이 처리)")
    void screenPath_anonymous_notBlocked() throws Exception {
        int status = mockMvc.perform(request(HttpMethod.GET, "/inventory")).andReturn().getResponse().getStatus();

        assertThat(status).isNotIn(401, 403);
    }

    @Test
    @DisplayName("로그인했어도 CSRF 토큰 없이 변경 요청을 보내면 403 CSRF_INVALID다")
    void changeRequest_withoutCsrf_returns403CsrfInvalid() throws Exception {
        mockMvc.perform(request(HttpMethod.POST, "/api/recalls").with(user(loginUser(Role.QUALITY_MANAGER))))
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.code").value("CSRF_INVALID"));
    }

    private static MockHttpServletRequestBuilder withCsrf(HttpMethod method, MockHttpServletRequestBuilder builder) {
        return HttpMethod.GET.equals(method) ? builder : builder.with(csrf());
    }

    private static LoginUser loginUser(Role role) {
        return new LoginUser(1, role.name().toLowerCase(), "unused", role.label(), role, true);
    }
}
