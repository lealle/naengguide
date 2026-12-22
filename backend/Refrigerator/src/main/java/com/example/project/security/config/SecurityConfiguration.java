package com.example.project.security.config;


import static org.springframework.http.HttpMethod.DELETE;
import static org.springframework.http.HttpMethod.GET;
import static org.springframework.http.HttpMethod.POST;
import static org.springframework.security.config.http.SessionCreationPolicy.STATELESS;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.authentication.AuthenticationProvider;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.security.web.authentication.logout.LogoutHandler;
import org.springframework.web.cors.CorsUtils;

import lombok.RequiredArgsConstructor;

@Configuration
@EnableWebSecurity
@RequiredArgsConstructor
@EnableMethodSecurity
public class SecurityConfiguration {

	// 인증 없이 접근 가능한 URL 목록 (모든 메서드).
	// 기본은 "인증 필요"이고, 여기에 적힌 것만 공개한다. 새 API 는 따로 열지 않으면 보호된다.
	// 사용자 데이터를 다루는 경로(냉장고·공구·채팅 등)는 컨트롤러가 @AuthenticationPrincipal 을 쓰므로 여기 두지 않는다.
    private static final String[] WHITE_LIST_URL = {
            "/api/v1/auth/**",   // 가입·로그인·토큰 재발급·로그아웃
            "/api/auth/**",      // 구글 로그인, 이메일 인증
            "/api/test",
            "/v2/api-docs",
            "/v3/api-docs",
            "/v3/api-docs/**",
            "/swagger-resources",
            "/swagger-resources/**",
            "/configuration/ui",
            "/configuration/security",
            "/swagger-ui/**",
            "/webjars/**",
            "/swagger-ui.html",
            "/",
            "/index.html",
            "/login.html",
            "/register.html",
            "/css/**",
            "/js/**",
            "/ws-stomp/**",      // 웹소켓 핸드셰이크. CONNECT 인증·구독 멤버 확인은 WebSocketConfig 인터셉터 담당
            "/pub/**",
            "/sub/**"
    };
    private final JwtAuthenticationFilter jwtAuthFilter;
    private final AuthenticationProvider authenticationProvider;
    private final LogoutHandler logoutHandler;

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        http
                .csrf(AbstractHttpConfigurer::disable) // REST API이므로 CSRF 비활성화
                .authorizeHttpRequests(req ->
                        // CORS 사전 요청(OPTIONS + Origin + Access-Control-Request-Method)은 토큰을 싣지 않는다.
                        // 보안 단계는 통과시키고, 출처 허용 여부는 MVC CORS 설정(WebConfig)이 판단한다.
                        req.requestMatchers(CorsUtils::isPreFlightRequest).permitAll()
                                .requestMatchers("/api/v1/auth/admin/**").hasAuthority("ADMIN")
                                .requestMatchers(WHITE_LIST_URL).permitAll() // 화이트리스트 허용
                                .requestMatchers(GET, "/api/user/check-nickname").permitAll() // 가입 화면 닉네임 중복체크
                                .requestMatchers(GET, "/api/neighborhoods/**").permitAll() // 가입 화면 지역검색
                                .requestMatchers(GET, "/api/route/**").permitAll()
                                // 레시피: 조회는 공개, 삭제·이미지 교체는 관리자만.
                                // Recipe 엔티티에 작성자 필드가 없어 "작성자 본인" 기준을 둘 수 없음 → 관리용 기능으로 봄.
                                // 권한 문자열은 Users.getAuthorities() 가 Role 이름 그대로("ADMIN")라 hasRole 이 아닌 hasAuthority.
                                .requestMatchers(GET, "/api/recipes/**").permitAll()
                                .requestMatchers(DELETE, "/api/recipes/*").hasAuthority("ADMIN")
                                .requestMatchers(POST, "/api/recipes/*/image").hasAuthority("ADMIN")

                                // 그 외 모든 요청(모든 /api/** 포함)은 인증 필요. 포괄 permitAll 없음.
                                .anyRequest().authenticated()
                )
                // 비로그인(깨진·만료 토큰 포함) → 401, 로그인했지만 권한 부족 → 403. 본문은 에러 계약 JSON.
                .exceptionHandling(ex -> ex
                        .authenticationEntryPoint(SecurityErrorResponder.unauthorized())
                        .accessDeniedHandler(SecurityErrorResponder.forbidden()))
                .sessionManagement(session -> session.sessionCreationPolicy(STATELESS)) // 세션 미사용
                .authenticationProvider(authenticationProvider)
                .addFilterBefore(jwtAuthFilter, UsernamePasswordAuthenticationFilter.class)
                .logout(logout ->
                        logout.logoutUrl("/api/v1/auth/logout")
                                .addLogoutHandler(logoutHandler)
                                .logoutSuccessHandler((request, response, authentication) -> SecurityContextHolder.clearContext())
                )
        ;

        return http.build();
    }
}
