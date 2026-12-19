package com.safeoo.controller.auth;

import java.util.List;

import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.logout.SecurityContextLogoutHandler;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.security.web.csrf.CsrfTokenRepository;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.safeoo.controller.ApiError;
import com.safeoo.service.auth.LoginUser;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;

/** 로그인·로그아웃·내 정보·CSRF 토큰 발급 (F08-01, PROJECT_SPEC §10.1 "인증과 CSRF", §10.2). */
@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private final AuthenticationManager authenticationManager;
    private final SecurityContextRepository securityContextRepository;
    private final CsrfTokenRepository csrfTokenRepository;

    public AuthController(AuthenticationManager authenticationManager,
                          SecurityContextRepository securityContextRepository,
                          CsrfTokenRepository csrfTokenRepository) {
        this.authenticationManager = authenticationManager;
        this.securityContextRepository = securityContextRepository;
        this.csrfTokenRepository = csrfTokenRepository;
    }

    /** 토큰을 {@code XSRF-TOKEN} 쿠키로 내려준다. 화면은 첫 진입과 로그인·로그아웃 직후에 부른다. */
    @GetMapping("/csrf")
    public ResponseEntity<Void> csrf(CsrfToken token) {
        token.getToken(); // 읽어야 토큰이 만들어지고 쿠키가 실린다
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
    }

    @PostMapping("/login")
    public Me login(@Valid @RequestBody LoginRequest body, HttpServletRequest request, HttpServletResponse response) {
        Authentication authentication;
        try {
            authentication = authenticationManager.authenticate(
                UsernamePasswordAuthenticationToken.unauthenticated(body.username(), body.password()));
        } catch (AuthenticationException e) {
            throw new LoginFailed();
        }
        // 세션 고정 공격 방지: 로그인 전 세션 ID를 쓰지 않는다
        request.getSession(true);
        request.changeSessionId();

        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(authentication);
        SecurityContextHolder.setContext(context);
        securityContextRepository.saveContext(context, request, response);

        // 로그인 전 토큰은 버린다. 화면은 응답을 받은 뒤 /api/auth/csrf로 새 토큰을 받는다
        csrfTokenRepository.saveToken(null, request, response);
        return Me.of((LoginUser) authentication.getPrincipal());
    }

    @PostMapping("/logout")
    public ResponseEntity<Void> logout(Authentication authentication, HttpServletRequest request,
                                       HttpServletResponse response) {
        new SecurityContextLogoutHandler().logout(request, response, authentication);
        csrfTokenRepository.saveToken(null, request, response);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/me")
    public Me me(@AuthenticationPrincipal LoginUser user) {
        return Me.of(user);
    }

    @ExceptionHandler(LoginFailed.class)
    @ResponseStatus(HttpStatus.UNAUTHORIZED)
    ApiError loginFailed() {
        return ApiError.of("LOGIN_FAILED", "아이디 또는 비밀번호가 올바르지 않습니다.");
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    ApiError invalidBody(MethodArgumentNotValidException e) {
        List<ApiError.Detail> details = e.getBindingResult().getFieldErrors().stream()
            .map(f -> new ApiError.Detail(f.getField(), "입력하세요."))
            .toList();
        return ApiError.of("VALIDATION_FAILED", "아이디와 비밀번호를 입력하세요.", details);
    }

    public record LoginRequest(@NotBlank String username, @NotBlank String password) {}

    /** 화면 메뉴 구성용. 역할은 {@code INVENTORY_MANAGER}·{@code QUALITY_MANAGER}·{@code ADMIN}. */
    public record Me(Integer userId, String username, String name, String role) {
        static Me of(LoginUser user) {
            return new Me(user.userId(), user.getUsername(), user.displayName(),
                user.role() == null ? null : user.role().name());
        }
    }

    /** 아이디 없음·비밀번호 불일치·비활성 계정을 구분하지 않고 같은 응답을 준다(계정 존재 여부 노출 방지). */
    static class LoginFailed extends RuntimeException {
    }
}
