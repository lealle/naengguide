package com.example.project.security.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.authentication.AuthenticationProvider;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.web.authentication.logout.LogoutHandler;
import org.springframework.test.context.junit.jupiter.web.SpringJUnitWebConfig;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;

import com.example.project.member.domain.Users;
import com.example.project.security.token.TokenRepository;
import com.example.project.security.user.Role;

/**
 * W5: 보호 API 는 기본 인증 필요.
 * - 비로그인(또는 깨진 토큰) → 401 + 에러 계약 JSON(code=UNAUTHORIZED)
 * - 로그인했지만 권한 부족 → 403 + 에러 계약 JSON(code=FORBIDDEN)
 * - 명시적 공개 경로(로그인·가입·닉네임 중복·동네 검색·레시피 조회·문서·웹소켓 핸드셰이크)는 계속 공개
 * DB·Redis 없이 SecurityConfiguration 만 로드, 컨트롤러는 모든 경로 200 을 돌려주는 가짜.
 */
@SpringJUnitWebConfig(classes = {SecurityConfiguration.class, SecurityDefaultAuthTest.TestConfig.class})
class SecurityDefaultAuthTest {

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

    private static RequestPostProcessor loginAs(Role role) {
        Users user = Users.builder().userId(1L).email("u@test").role(role).build();
        return authentication(new UsernamePasswordAuthenticationToken(user, null, user.getAuthorities()));
    }

    /** 사용자 데이터를 다루는 보호 API. 기존에는 화이트리스트나 "/api/**" permitAll 로 비로그인 통과했던 것 포함. */
    private static List<MockHttpServletRequestBuilder> protectedRequests() {
        return List.of(
                get("/api/fridge/items"),
                get("/api/fridge/items/plain"),
                delete("/api/fridge/items/1"),
                post("/api/fridge/ingredients"),
                post("/api/fridge/ingredients/resolve"),
                post("/api/fridge/ingredients/multi"),
                get("/api/fridge/pantry"),
                get("/api/fridge/recommend"),
                get("/api/expenses"),
                put("/api/expenses/1"),
                get("/api/notifications"),
                patch("/api/notifications/1/read"),
                get("/api/group-buy"),
                post("/api/group-buy"),
                get("/api/group-buy/5"),
                post("/api/chat/room/group-buy/1"),
                get("/api/chat/rooms"),
                get("/api/user/me"),
                post("/api/receipt/upload"),
                get("/api/v1/management"),
                get("/api/v1/admin"),
                get("/api/v1/demo-controller"),
                get("/api/unknown-future-endpoint"),
                get("/admin"));
    }

    @Test
    void quickRegistrationRequiresAdminEvenInsideAuthNamespace() throws Exception {
        String path = "/api/v1/auth/admin/create";
        mvc.perform(post(path)).andExpect(status().isUnauthorized());
        mvc.perform(post(path).with(loginAs(Role.USER))).andExpect(status().isForbidden());
        mvc.perform(post(path).with(loginAs(Role.ADMIN))).andExpect(status().isOk());
    }

    @Test
    void 비로그인_보호_API는_401_에러계약_JSON() throws Exception {
        for (MockHttpServletRequestBuilder req : protectedRequests()) {
            mvc.perform(req)
                    .andExpect(status().isUnauthorized())
                    .andExpect(header().string("Content-Type", "application/json;charset=UTF-8"))
                    .andExpect(jsonPath("$.success").value(false))
                    .andExpect(jsonPath("$.code").value("UNAUTHORIZED"))
                    .andExpect(jsonPath("$.message").isNotEmpty())
                    .andExpect(jsonPath("$.traceId").isNotEmpty());
        }
    }

    @Test
    void 깨진_토큰도_익명으로_보고_401() throws Exception {
        mvc.perform(get("/api/fridge/items").header("Authorization", "Bearer not-a-jwt"))
                .andExpect(status().isUnauthorized());
        mvc.perform(get("/api/notifications").header("Authorization", "Bearer null"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void 로그인_사용자는_보호_API_통과() throws Exception {
        for (MockHttpServletRequestBuilder req : protectedRequests()) {
            String uri = req.buildRequest(context.getServletContext()).getRequestURI();
            if (uri.startsWith("/api/v1/management") || uri.startsWith("/api/v1/admin") || uri.equals("/admin")) {
                continue; // 관리자 전용 또는 비 API 경로는 아래 별도 검증
            }
            mvc.perform(req.with(loginAs(Role.USER))).andExpect(status().isOk());
        }
    }

    @Test
    void 로그인했지만_권한_부족은_403_에러계약_JSON() throws Exception {
        mvc.perform(delete("/api/recipes/1").with(loginAs(Role.USER)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.code").value("FORBIDDEN"))
                .andExpect(jsonPath("$.traceId").isNotEmpty());
        mvc.perform(post("/api/recipes/1/image").with(loginAs(Role.USER)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    }

    @Test
    void 관리자는_관리자_전용_경로_통과() throws Exception {
        mvc.perform(delete("/api/recipes/1").with(loginAs(Role.ADMIN))).andExpect(status().isOk());
    }

    @Test
    void 명시적_공개_경로는_비로그인_통과() throws Exception {
        // 모바일 클라이언트가 로그인 전에 부르는 경로
        mvc.perform(post("/api/v1/auth/register")).andExpect(status().isOk());
        mvc.perform(post("/api/v1/auth/authenticate")).andExpect(status().isOk());
        mvc.perform(post("/api/v1/auth/refresh-token")).andExpect(status().isOk());
        mvc.perform(post("/api/auth/google/signin")).andExpect(status().isOk());
        mvc.perform(post("/api/auth/google/register-complete")).andExpect(status().isOk());
        mvc.perform(post("/api/auth/email-request")).andExpect(status().isOk());
        mvc.perform(post("/api/auth/email-verify")).andExpect(status().isOk());
        mvc.perform(get("/api/user/check-nickname")).andExpect(status().isOk());
        mvc.perform(get("/api/neighborhoods/search")).andExpect(status().isOk());
        // 기존 결정으로 공개 유지
        mvc.perform(get("/api/recipes/1")).andExpect(status().isOk());
        mvc.perform(get("/v3/api-docs")).andExpect(status().isOk());
        mvc.perform(get("/swagger-ui/index.html")).andExpect(status().isOk());
        // STOMP 핸드셰이크 (구독·발행 인가는 WebSocketConfig 인터셉터 담당)
        mvc.perform(get("/ws-stomp/info")).andExpect(status().isOk());
    }

    @Test
    void CORS_사전요청만_보안_단계_통과_일반_OPTIONS는_401() throws Exception {
        int preflight = mvc.perform(options("/api/fridge/items")
                        .header("Origin", "http://localhost:3000")
                        .header("Access-Control-Request-Method", "GET"))
                .andReturn().getResponse().getStatus();
        assertThat(preflight).as("사전 요청은 인증 대상 아님(출처 판단은 MVC CORS)").isNotEqualTo(401);

        mvc.perform(options("/api/fridge/items")).andExpect(status().isUnauthorized());
    }

    @Test
    void 공개_경로_옆의_비공개_메서드는_보호() throws Exception {
        // check-nickname 은 GET 만 공개, 같은 "/api/user" 의 다른 경로는 보호
        mvc.perform(post("/api/user/check-nickname")).andExpect(status().isUnauthorized());
        // 레시피는 GET 만 공개
        mvc.perform(delete("/api/recipes/1")).andExpect(status().isUnauthorized());
    }
}
