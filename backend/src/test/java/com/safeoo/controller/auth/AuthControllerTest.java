package com.safeoo.controller.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.given;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import com.safeoo.config.SecurityConfig;
import com.safeoo.dao.AppUserDao;
import com.safeoo.dao.AppUserDao.AppUser;
import com.safeoo.service.auth.AppUserDetailsService;

import jakarta.servlet.http.Cookie;

/**
 * 로그인·로그아웃·내 정보·CSRF (F08-01, PROJECT_SPEC §10.1 "인증과 CSRF").
 * 화면과 같은 순서로 부른다: {@code GET /api/auth/csrf}로 쿠키를 받고, 변경 요청에 그 값을 {@code X-XSRF-TOKEN} 헤더로 보낸다.
 * (spring-security-test의 csrf() 도우미는 토큰 저장소를 바꿔 끼워 실제 쿠키 동작을 가리므로 쓰지 않는다.)
 */
@WebMvcTest(AuthController.class)
@Import({SecurityConfig.class, AppUserDetailsService.class})
class AuthControllerTest {

    private static final String PASSWORD = "correct-password";
    private static final String HASH = new BCryptPasswordEncoder().encode(PASSWORD);

    @Autowired
    MockMvc mockMvc;

    @MockitoBean
    AppUserDao appUserDao;

    @BeforeEach
    void users() {
        given(appUserDao.findByUsername(anyString())).willReturn(Optional.empty());
        given(appUserDao.findByUsername("quality"))
            .willReturn(Optional.of(new AppUser(2, "quality", HASH, "QUALITY_MANAGER", "품질관리 담당자", true)));
        given(appUserDao.findByUsername("retired"))
            .willReturn(Optional.of(new AppUser(9, "retired", HASH, "ADMIN", "퇴사자", false)));
    }

    @Test
    @DisplayName("CSRF 발급은 204와 함께 스크립트가 읽을 수 있는 XSRF-TOKEN 쿠키를 주고 캐시를 막는다")
    void csrf_anonymous_setsReadableCookie() throws Exception {
        MvcResult result = mockMvc.perform(get("/api/auth/csrf"))
            .andExpect(status().isNoContent())
            .andExpect(header().string("Cache-Control", org.hamcrest.Matchers.containsString("no-store")))
            .andReturn();

        Cookie token = result.getResponse().getCookie("XSRF-TOKEN");
        assertThat(token).isNotNull();
        assertThat(token.getValue()).isNotBlank();
        assertThat(token.isHttpOnly()).isFalse();
    }

    @Test
    @DisplayName("발급받은 쿠키 값을 X-XSRF-TOKEN 헤더로 보내면 로그인된다")
    void login_withIssuedCsrfToken_succeeds() throws Exception {
        Cookie token = mockMvc.perform(get("/api/auth/csrf")).andReturn().getResponse().getCookie("XSRF-TOKEN");

        mockMvc.perform(post("/api/auth/login").cookie(token).header("X-XSRF-TOKEN", token.getValue())
                .contentType(MediaType.APPLICATION_JSON).content(credentials("quality", PASSWORD)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.userId").value(2))
            .andExpect(jsonPath("$.username").value("quality"))
            .andExpect(jsonPath("$.name").value("품질관리 담당자"))
            .andExpect(jsonPath("$.role").value("QUALITY_MANAGER"));
    }

    @Test
    @DisplayName("CSRF 토큰 없이 로그인하면 403 CSRF_INVALID다")
    void login_withoutCsrf_returns403() throws Exception {
        mockMvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content(credentials("quality", PASSWORD)))
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.code").value("CSRF_INVALID"));
    }

    @Test
    @DisplayName("비밀번호가 틀리면 401 LOGIN_FAILED다")
    void login_wrongPassword_returns401() throws Exception {
        login("quality", "wrong").andExpect(status().isUnauthorized())
            .andExpect(jsonPath("$.code").value("LOGIN_FAILED"));
    }

    @Test
    @DisplayName("없는 아이디도 비밀번호 오류와 같은 401 LOGIN_FAILED다")
    void login_unknownUser_returnsSameError() throws Exception {
        login("nobody", PASSWORD).andExpect(status().isUnauthorized())
            .andExpect(jsonPath("$.code").value("LOGIN_FAILED"));
    }

    @Test
    @DisplayName("비활성 계정은 비밀번호가 맞아도 401 LOGIN_FAILED다")
    void login_inactiveUser_returns401() throws Exception {
        login("retired", PASSWORD).andExpect(status().isUnauthorized())
            .andExpect(jsonPath("$.code").value("LOGIN_FAILED"));
    }

    @Test
    @DisplayName("아이디나 비밀번호가 비어 있으면 400 VALIDATION_FAILED와 필드 목록을 준다")
    void login_blankFields_returns400() throws Exception {
        login("", "").andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
            .andExpect(jsonPath("$.details.length()").value(2));
    }

    @Test
    @DisplayName("로그인하면 세션 ID가 바뀌고, 로그인 전 CSRF 쿠키는 지워진다")
    void login_success_rotatesSessionAndCsrf() throws Exception {
        MockHttpSession before = new MockHttpSession();
        String beforeId = before.getId();

        MvcResult result = mockMvc.perform(withToken(post("/api/auth/login").session(before))
                .contentType(MediaType.APPLICATION_JSON).content(credentials("quality", PASSWORD)))
            .andExpect(status().isOk())
            .andReturn();

        assertThat(result.getRequest().getSession(false).getId()).isNotEqualTo(beforeId);
        Cookie cleared = result.getResponse().getCookie("XSRF-TOKEN");
        assertThat(cleared).isNotNull();
        assertThat(cleared.getMaxAge()).isZero();
    }

    @Test
    @DisplayName("로그인한 세션으로 내 정보를 조회한다")
    void me_afterLogin_returnsUser() throws Exception {
        MockHttpSession session = loggedInSession();

        mockMvc.perform(get("/api/auth/me").session(session))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.username").value("quality"))
            .andExpect(jsonPath("$.role").value("QUALITY_MANAGER"));
    }

    @Test
    @DisplayName("로그인하지 않으면 내 정보는 401 AUTH_REQUIRED다")
    void me_anonymous_returns401() throws Exception {
        mockMvc.perform(get("/api/auth/me"))
            .andExpect(status().isUnauthorized())
            .andExpect(jsonPath("$.code").value("AUTH_REQUIRED"));
    }

    @Test
    @DisplayName("로그아웃하면 204이고, 같은 세션으로는 더 이상 내 정보를 볼 수 없다")
    void logout_thenMe_returns401() throws Exception {
        MockHttpSession session = loggedInSession();

        mockMvc.perform(withToken(post("/api/auth/logout").session(session)))
            .andExpect(status().isNoContent());

        mockMvc.perform(get("/api/auth/me").session(session))
            .andExpect(status().isUnauthorized());
    }

    private MockHttpSession loggedInSession() throws Exception {
        MvcResult result = login("quality", PASSWORD).andExpect(status().isOk()).andReturn();
        return (MockHttpSession) result.getRequest().getSession(false);
    }

    private org.springframework.test.web.servlet.ResultActions login(String username, String password)
            throws Exception {
        return mockMvc.perform(withToken(post("/api/auth/login"))
            .contentType(MediaType.APPLICATION_JSON).content(credentials(username, password)));
    }

    /** 새 CSRF 토큰을 받아 쿠키와 헤더에 싣는다(로그인·로그아웃 뒤에는 토큰이 바뀌므로 요청마다 새로 받는다). */
    private MockHttpServletRequestBuilder withToken(MockHttpServletRequestBuilder builder) throws Exception {
        Cookie token = mockMvc.perform(get("/api/auth/csrf")).andReturn().getResponse().getCookie("XSRF-TOKEN");
        return builder.cookie(token).header("X-XSRF-TOKEN", token.getValue());
    }

    private static String credentials(String username, String password) {
        return "{\"username\":\"" + username + "\",\"password\":\"" + password + "\"}";
    }
}
