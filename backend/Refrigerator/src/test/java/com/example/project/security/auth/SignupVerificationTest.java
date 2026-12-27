package com.example.project.security.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicLong;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import com.example.project.global.neighborhood.Neighborhood;
import com.example.project.global.neighborhood.NeighborhoodRepository;
import com.example.project.member.domain.Users;
import com.example.project.member.repository.UsersRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/** 가입할 때 이메일을 정말 인증했는지 서버가 확인하는지, 실제 HTTP 진입점과 DB(H2)로 확인한다. */
@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:signup;MODE=Oracle;DB_CLOSE_DELAY=-1")
@AutoConfigureMockMvc
@ActiveProfiles("test")
class SignupVerificationTest {

    private static final String CODE = "123456";
    private static final String PASSWORD = "test-password-1";
    private static final Long JONGNO = 11110L;
    private static final AtomicLong SEQUENCE = new AtomicLong();

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper json;
    @Autowired UsersRepository users;
    @Autowired PasswordEncoder encoder;
    @Autowired NeighborhoodRepository neighborhoods;
    @Autowired SignupVerificationService signupVerification;

    private String email;

    @BeforeEach
    void setUp() {
        neighborhoods.save(new Neighborhood(JONGNO, "서울특별시", "종로구"));
        email = "new" + SEQUENCE.incrementAndGet() + "@example.com";
    }

    @Test
    @DisplayName("인증한 이메일로 가입하고, 같은 확인값을 두 번 쓸 수 없다")
    void verifiedEmailCanSignUpOnce() throws Exception {
        String token = verify(email);

        register(email, token).andExpect(status().isOk()).andExpect(jsonPath("$.access_token").isNotEmpty());

        assertNotVerified(register(email, token));
        assertThat(accounts(email)).isEqualTo(1);
    }

    @Test
    @DisplayName("확인값이 없거나, 틀리거나, 다른 이메일의 값이거나, 30분이 지났으면 가입할 수 없다")
    void unverifiedEmailCannotSignUp() throws Exception {
        assertNotVerified(register(email, null));

        String token = verify(email);
        String others = verify("other-" + email);
        assertNotVerified(register(email, null));
        assertNotVerified(register(email, "wrong"));
        assertNotVerified(register(email, others));

        jdbc.update("update signup_tickets set expires_at = ? where email = ?", LocalDateTime.now().minusSeconds(1), email);
        assertNotVerified(register(email, token));
        assertThat(accounts(email)).isZero();
    }

    @Test
    @DisplayName("이미 가입된 이메일인지는 그 이메일을 인증한 사람에게만 알린다")
    void onlyTheOwnerLearnsTheEmailIsTaken() throws Exception {
        saveMember(email);

        assertNotVerified(register(email, null));
        register(email, verify(email)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("이미 가입된 이메일 주소입니다. 로그인을 시도해 주세요."));
    }

    @Test
    @DisplayName("다른 이유로 가입하지 못하면 확인값이 남아, 고쳐서 다시 가입할 수 있다")
    void failedSignupKeepsTheTicket() throws Exception {
        String token = verify(email);

        register(email, token, 99999L).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("동네를 찾지 못했습니다. 주소를 다시 선택해 주세요."));
        assertThat(accounts(email)).isZero();

        register(email, token).andExpect(status().isOk());
    }

    @Test
    @DisplayName("같은 확인값으로 동시에 가입해도 계정은 하나만 생긴다")
    void parallelSignupsMakeOneAccount() throws Exception {
        String token = verify(email);
        ExecutorService pool = Executors.newFixedThreadPool(6);
        List<Callable<Integer>> signups = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            signups.add(() -> register(email, token).andReturn().getResponse().getStatus());
        }
        List<Integer> results = new ArrayList<>();
        for (Future<Integer> result : pool.invokeAll(signups)) {
            results.add(result.get());
        }
        pool.shutdown();

        assertThat(results).filteredOn(status -> status == 200).hasSize(1);
        assertThat(results).filteredOn(status -> status == 400).hasSize(5);
        assertThat(accounts(email)).isEqualTo(1);
    }

    @Test
    @DisplayName("인증한 주소로 저장하고, 대문자나 공백을 넣어 가입한 사람은 적은 그대로 로그인할 수 있다")
    void storesTheVerifiedAddress() throws Exception {
        String typed = " " + email.toUpperCase() + " ";

        register(typed, verify(typed)).andExpect(status().isOk());

        assertThat(accounts(email)).isEqualTo(1);
        for (String spelling : List.of(typed, email)) {
            login(spelling, PASSWORD).andExpect(status().isOk());
        }
        login(typed, "wrong").andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("예전에 대문자로 저장된 회원은 그대로 로그인하고, 같은 주소로 또 가입할 수 없다")
    void membersStoredWithCapitalsAreFound() throws Exception {
        String stored = "Old-" + email;
        saveMember(stored);

        login(stored, PASSWORD).andExpect(status().isOk());
        register(stored, verify(stored)).andExpect(status().isConflict());
    }

    @Test
    @DisplayName("확인값은 해시로만 저장하고, 정리할 때 만료된 값만 지운다")
    void ticketsAreHashedAndCleanedUp() throws Exception {
        String token = verify(email);
        String expired = "expired-" + email;
        verify(expired);
        jdbc.update("update signup_tickets set expires_at = ? where email = ?", LocalDateTime.now().minusSeconds(1), expired);

        signupVerification.deleteExpired();

        assertThat(jdbc.queryForList("select token_hash from signup_tickets where email = ?", String.class, expired)).isEmpty();
        assertThat(jdbc.queryForObject("select token_hash from signup_tickets where email = ?", String.class, email))
                .hasSize(64).isNotEqualTo(token);
        register(email, token).andExpect(status().isOk());
    }

    private void saveMember(String address) {
        users.save(Users.builder().nickname("member").email(address).password(encoder.encode(PASSWORD)).build());
    }

    /** 메일로 받은 번호를 맞게 넣고, 가입할 때 쓸 확인값을 받는다. */
    private String verify(String address) throws Exception {
        jdbc.update("insert into email_auth(email, auth_code, expiration_time) values (?, ?, ?)",
                address.trim().toLowerCase(), CODE, LocalDateTime.now().plusMinutes(5));
        String body = mvc.perform(post("/api/auth/email-verify").param("email", address).param("code", CODE))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        JsonNode result = json.readTree(body);
        return result.path("signupToken").textValue();
    }

    private ResultActions register(String address, String token) throws Exception {
        return register(address, token, JONGNO);
    }

    private ResultActions register(String address, String token, Long neighborhoodId) throws Exception {
        Map<String, Object> body = new HashMap<>(Map.of("nickname", "new", "email", address, "password", PASSWORD,
                "gender", "F", "age", 30, "neighborhoodId", neighborhoodId));
        body.put("emailToken", token);
        return send("/api/v1/auth/register", body);
    }

    /** 같은 1초 안에 만든 토큰은 값이 같아 저장하지 못하므로, 앞서 만든 토큰을 먼저 지운다. */
    private ResultActions login(String address, String password) throws Exception {
        jdbc.update("delete from token");
        return send("/api/v1/auth/authenticate", Map.of("email", address, "password", password));
    }

    private ResultActions send(String path, Map<String, Object> body) throws Exception {
        return mvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body)));
    }

    private static void assertNotVerified(ResultActions result) throws Exception {
        result.andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("EMAIL_NOT_VERIFIED"))
                .andExpect(jsonPath("$.error").value("이메일 인증을 다시 해 주세요."));
    }

    private long accounts(String address) {
        return jdbc.queryForObject("select count(*) from users where email = ?", Long.class, address);
    }
}
