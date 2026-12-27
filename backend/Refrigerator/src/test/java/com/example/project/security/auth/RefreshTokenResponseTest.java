package com.example.project.security.auth;

import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.blankOrNullString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.concurrent.atomic.AtomicLong;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import com.example.project.member.domain.Users;
import com.example.project.member.repository.UsersRepository;
import com.example.project.security.token.LoginSessionService;
import com.example.project.security.token.TokenRepository;

/** 재발급 요청의 실패는 모두 401 이어야 앱이 "다시 로그인"과 "서버 장애"를 구분할 수 있다. */
@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:refresh-token;MODE=Oracle;DB_CLOSE_DELAY=-1")
@AutoConfigureMockMvc
@ActiveProfiles("test")
class RefreshTokenResponseTest {

    private static final String URL = "/api/v1/auth/refresh-token";
    private static final AtomicLong SEQUENCE = new AtomicLong();

    @Autowired private MockMvc mvc;
    @Autowired private LoginSessionService loginSessions;
    @Autowired private TokenRepository tokens;
    @Autowired private UsersRepository usersRepository;

    private Users user;

    @BeforeEach
    void setUp() {
        long n = SEQUENCE.incrementAndGet();
        user = usersRepository.save(Users.builder().nickname("refresh" + n).email("refresh" + n + "@test").build());
    }

    @Test
    void 유효한_토큰이면_새_토큰과_사용자_번호를_준다() throws Exception {
        mvc.perform(post(URL).header(HttpHeaders.AUTHORIZATION, "Bearer " + loginSessions.open(user).refreshToken()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.access_token").value(not(blankOrNullString())))
                .andExpect(jsonPath("$.user_id").value(user.getUserId()));
    }

    @ParameterizedTest
    @ValueSource(strings = { "Bearer not-a-jwt", "Bearer ", "Basic abc",
            "Bearer eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiJhQHRlc3QifQ.AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA" })
    void 형식이나_서명이_틀리면_401(String header) throws Exception {
        mvc.perform(post(URL).header(HttpHeaders.AUTHORIZATION, header))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
    }

    @Test
    void 토큰이_없으면_401() throws Exception {
        mvc.perform(post(URL)).andExpect(status().isUnauthorized());
    }

    @Test
    void 탈퇴해서_없는_사용자의_토큰이면_401() throws Exception {
        String token = loginSessions.open(user).refreshToken();
        tokens.deleteAll();
        usersRepository.delete(user);

        mvc.perform(post(URL).header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isUnauthorized());
    }
}
