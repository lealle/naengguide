package com.example.project.security.config;


import static org.springframework.http.HttpMethod.DELETE;
import static org.springframework.http.HttpMethod.GET;
import static org.springframework.http.HttpMethod.POST;
import static org.springframework.http.HttpMethod.PUT;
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

import lombok.RequiredArgsConstructor;

@Configuration
@EnableWebSecurity
@RequiredArgsConstructor
@EnableMethodSecurity
public class SecurityConfiguration {

	// 인증 없이 접근 가능한 URL 목록
    private static final String[] WHITE_LIST_URL = {
            "/api/v1/auth/**",
            "/api/auth/**",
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
            "/ws-stomp/**",      // 1. 웹소켓 엔드포인트 추가
            "/pub/**",           // 2. 메시지 발행 경로 추가 (컨트롤러 입구)
            "/sub/**" ,
            "/api/fridge/items/**",
            "/api/fridge/ingredients/resolve",
            "/api/fridge/ingredients",
            "/api/chat/room/group-buy",
            "/api/group-buy"
    };
    private final JwtAuthenticationFilter jwtAuthFilter;
    private final AuthenticationProvider authenticationProvider;
    private final LogoutHandler logoutHandler;

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        http
                .csrf(AbstractHttpConfigurer::disable) // REST API이므로 CSRF 비활성화
                .authorizeHttpRequests(req ->
                        req.requestMatchers(WHITE_LIST_URL).permitAll() // 화이트리스트 허용
                                .requestMatchers(GET, "/api/user/check-nickname").permitAll() // 중복체크 허용
                                .requestMatchers(GET, "/api/neighborhoods/**").permitAll() // 지역검색 허용
                                .requestMatchers("/ws-stomp/**").permitAll() // 웹소켓 핸드쉐이크 허용
                                .requestMatchers(GET, "/api/route/**").permitAll()
                                // 레시피: 조회는 공개, 삭제·이미지 교체는 관리자만.
                                // Recipe 엔티티에 작성자 필드가 없어 "작성자 본인" 기준을 둘 수 없음 → 관리용 기능으로 봄.
                                // 권한 문자열은 Users.getAuthorities() 가 Role 이름 그대로("ADMIN")라 hasRole 이 아닌 hasAuthority.
                                .requestMatchers(GET, "/api/recipes/**").permitAll()
                                .requestMatchers(DELETE, "/api/recipes/*").hasAuthority("ADMIN")
                                .requestMatchers(POST, "/api/recipes/*/image").hasAuthority("ADMIN")

                                // ★ 중요: 채팅과 공구 관련 API는 반드시 인증(Token) 필요
                                // 이렇게 설정해야 @AuthenticationPrincipal에 데이터가 정상적으로 들어옵니다.
                                // 규칙은 위에서부터 첫 매칭이 적용되므로, 아래 "/api/**" permitAll 보다 먼저 와야 함
                                .requestMatchers("/api/chat/**").authenticated()
                                .requestMatchers("/api/group-buy/**").authenticated()
                                .requestMatchers("/api/user/**").authenticated() // 유저 정보 관련 추가
                                .requestMatchers("/api/receipt/**").authenticated() // 영수증 분석(Gemini 유료 호출)은 로그인 필수

                                .requestMatchers("/api/**").permitAll() // 나머지 API 허용 (포괄 규칙은 구체 규칙 뒤)
                                .anyRequest().authenticated() // 그 외 모든 요청은 인증 필요
                )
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
