package com.example.project.security.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import com.example.project.member.domain.Users;
import com.example.project.member.repository.UsersRepository;
import com.example.project.security.token.LoginSessionService;
import com.fasterxml.jackson.databind.ObjectMapper;

/** 토큰의 시각은 초 단위다. 같은 1초 안에 로그인이나 재발급을 되풀이해도 되는지 확인한다. */
@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:repeated-login;MODE=Oracle;DB_CLOSE_DELAY=-1")
@AutoConfigureMockMvc
@ActiveProfiles("test")
class RepeatedLoginTest {

    private static final String PASSWORD = "test-password-1";
    private static final int TIMES = 8;
    private static final AtomicLong SEQUENCE = new AtomicLong();

    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper json;
    @Autowired private LoginSessionService loginSessions;
    @Autowired private PasswordEncoder encoder;
    @Autowired private UsersRepository users;

    private Users user;

    @BeforeEach
    void setUp() {
        String name = "again" + SEQUENCE.incrementAndGet();
        user = users.save(Users.builder().nickname(name).email(name + "@example.com")
                .password(encoder.encode(PASSWORD)).build());
    }

    @Test
    @DisplayName("곧바로 다시 로그인해도 되고, 마지막에 받은 토큰을 쓸 수 있다")
    void canLoginAgainWithinTheSameSecond() throws Exception {
        Set<String> tokens = new HashSet<>();
        String last = null;
        for (int i = 0; i < TIMES; i++) {
            last = accessToken(mvc.perform(post("/api/v1/auth/authenticate").contentType(MediaType.APPLICATION_JSON)
                    .content(json.writeValueAsString(Map.of("email", user.getEmail(), "password", PASSWORD)))));
            tokens.add(last);
        }

        assertThat(tokens).hasSize(TIMES);
        mvc.perform(get("/api/user/me").header(HttpHeaders.AUTHORIZATION, "Bearer " + last)).andExpect(status().isOk());
    }

    @Test
    @DisplayName("곧바로 다시 재발급받아도 된다")
    void canRenewAgainWithinTheSameSecond() throws Exception {
        String refreshToken = loginSessions.open(user).refreshToken();
        Set<String> tokens = new HashSet<>();
        for (int i = 0; i < TIMES; i++) {
            tokens.add(accessToken(mvc.perform(post("/api/v1/auth/refresh-token")
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + refreshToken))));
        }

        assertThat(tokens).hasSize(TIMES);
    }

    private String accessToken(ResultActions result) throws Exception {
        String body = result.andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return json.readTree(body).get("access_token").textValue();
    }
}
