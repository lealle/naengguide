package com.example.project.security.config;

import static org.mockito.Mockito.mock;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.authentication.AuthenticationProvider;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.web.authentication.logout.LogoutHandler;
import org.springframework.test.context.junit.jupiter.web.SpringJUnitWebConfig;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;

import com.example.project.security.token.TokenRepository;

/**
 * SecurityFilterChain 의 requestMatchers 순서 검증.
 * 넓은 permitAll("/api/**") 규칙이 채팅/공구/유저 보호 규칙을 가리지 않는지 확인한다.
 * DB·Redis 없이 SecurityConfiguration 만 로드한다.
 */
@SpringJUnitWebConfig(classes = {SecurityConfiguration.class, SecurityConfigurationOrderTest.TestConfig.class})
class SecurityConfigurationOrderTest {

    @Configuration
    @EnableWebMvc
    static class TestConfig {
        @Bean
        JwtAuthenticationFilter jwtAuthenticationFilter() {
            return new JwtAuthenticationFilter(mock(JwtService.class), mock(UserDetailsService.class),
                    mock(TokenRepository.class));
        }

        @Bean
        AuthenticationProvider authenticationProvider() {
            return mock(AuthenticationProvider.class);
        }

        @Bean
        LogoutHandler logoutHandler() {
            return mock(LogoutHandler.class);
        }

        @Bean
        CatchAllController catchAllController() {
            return new CatchAllController();
        }
    }

    @RestController
    static class CatchAllController {
        @RequestMapping("/**")
        String ok() {
            return "ok";
        }
    }

    @Autowired
    WebApplicationContext context;

    MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    }

    @Test
    void protectedPathsRequireAuthentication() throws Exception {
        // W5: 비로그인은 403 이 아니라 401 (로그인했지만 권한 부족만 403)
        mvc.perform(get("/api/chat/room/1")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/chat/room/1/leave")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/group-buy/5")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/user/me")).andExpect(status().isUnauthorized());
    }

    @Test
    void protectedPathsAllowAuthenticatedUser() throws Exception {
        mvc.perform(get("/api/chat/room/1").with(user("u"))).andExpect(status().isOk());
        mvc.perform(get("/api/group-buy/5").with(user("u"))).andExpect(status().isOk());
        mvc.perform(get("/api/user/me").with(user("u"))).andExpect(status().isOk());
    }

    @Test
    void explicitPublicPathsStayOpen() throws Exception {
        mvc.perform(get("/api/recipes/1")).andExpect(status().isOk());
        mvc.perform(get("/api/user/check-nickname")).andExpect(status().isOk());
        mvc.perform(get("/api/neighborhoods/seoul")).andExpect(status().isOk());
        // W5: "/api/chat/room/group-buy", "/api/group-buy" 화이트리스트 제거.
        // 해당 컨트롤러가 @AuthenticationPrincipal 을 바로 역참조(비로그인 시 NPE)하고, 모바일은 항상 토큰을 보낸다.
        mvc.perform(get("/api/chat/room/group-buy")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/group-buy")).andExpect(status().isUnauthorized());
    }

    @Test
    void remainingApiPathsNowRequireAuthentication() throws Exception {
        // W5: 기존 "/api/**" permitAll 제거. 명시 공개 경로 외 API 는 기본 인증 필요.
        mvc.perform(get("/api/fridge/items/1")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/notification")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/fridge/items/1").with(user("u"))).andExpect(status().isOk());
        mvc.perform(get("/api/notification").with(user("u"))).andExpect(status().isOk());
    }

    @Test
    void nonApiPathsRequireAuthentication() throws Exception {
        mvc.perform(get("/admin")).andExpect(status().isUnauthorized());
    }
}
