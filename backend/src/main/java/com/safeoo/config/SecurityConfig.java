package com.safeoo.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.ProviderManager;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import org.springframework.security.web.csrf.CsrfException;
import org.springframework.security.web.csrf.CsrfTokenRequestAttributeHandler;

import jakarta.servlet.http.HttpServletResponse;

/**
 * 인증·권한 (F08, PROJECT_SPEC §10.1 "인증과 CSRF").
 *
 * <ul>
 *   <li>세션 로그인(JSESSIONID). 로그인·로그아웃은 JSON API({@code /api/auth/**})로 하고 폼 로그인은 쓰지 않는다.</li>
 *   <li>CSRF: 토큰을 {@code XSRF-TOKEN} 쿠키로 주고, 화면이 변경 요청마다 {@code X-XSRF-TOKEN} 헤더로 돌려보낸다.</li>
 *   <li>오류: 미인증 401 {@code AUTH_REQUIRED}, 권한 없음 403 {@code FORBIDDEN}, 토큰 누락·불일치 403 {@code CSRF_INVALID}.</li>
 *   <li>API별 허용 역할: {@link ApiAccessRules}.</li>
 * </ul>
 */
@Configuration
@EnableWebSecurity
public class SecurityConfig {

    @Bean
    CookieCsrfTokenRepository csrfTokenRepository() {
        // 화면 스크립트가 읽어 헤더로 보내야 하므로 HttpOnly를 끈다(세션 쿠키는 HttpOnly 유지)
        CookieCsrfTokenRepository repository = CookieCsrfTokenRepository.withHttpOnlyFalse();
        repository.setCookieCustomizer(cookie -> cookie.path("/").sameSite("Lax"));
        return repository;
    }

    @Bean
    SecurityContextRepository securityContextRepository() {
        return new HttpSessionSecurityContextRepository();
    }

    @Bean
    PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    @Bean
    AuthenticationManager authenticationManager(UserDetailsService userDetailsService,
                                                PasswordEncoder passwordEncoder) {
        DaoAuthenticationProvider provider = new DaoAuthenticationProvider(userDetailsService);
        provider.setPasswordEncoder(passwordEncoder);
        return new ProviderManager(provider);
    }

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http, CookieCsrfTokenRepository csrfTokenRepository,
                                            SecurityContextRepository securityContextRepository) throws Exception {
        http
            .csrf(csrf -> csrf
                .csrfTokenRepository(csrfTokenRepository)
                // 쿠키 값을 헤더로 그대로 돌려받는 방식이라 토큰을 가리지 않는(XOR 없는) 처리기를 쓴다
                .csrfTokenRequestHandler(new CsrfTokenRequestAttributeHandler()))
            .securityContext(context -> context.securityContextRepository(securityContextRepository))
            .formLogin(AbstractHttpConfigurer::disable)
            .httpBasic(AbstractHttpConfigurer::disable)
            .logout(AbstractHttpConfigurer::disable)
            .requestCache(AbstractHttpConfigurer::disable)
            .exceptionHandling(errors -> errors
                .authenticationEntryPoint((request, response, e) -> ApiErrorWriter.write(response,
                    HttpServletResponse.SC_UNAUTHORIZED, "AUTH_REQUIRED", "로그인이 필요합니다."))
                .accessDeniedHandler((request, response, e) -> {
                    if (e instanceof CsrfException) {
                        ApiErrorWriter.write(response, HttpServletResponse.SC_FORBIDDEN, "CSRF_INVALID",
                            "보안 토큰이 없거나 맞지 않습니다. 다시 시도해 주세요.");
                    } else {
                        ApiErrorWriter.write(response, HttpServletResponse.SC_FORBIDDEN, "FORBIDDEN",
                            "이 기능을 사용할 권한이 없습니다.");
                    }
                }))
            .authorizeHttpRequests(ApiAccessRules::apply);
        return http.build();
    }
}
