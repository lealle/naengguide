package com.example.project.security.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import com.example.project.member.domain.Users;
import com.example.project.member.repository.UsersRepository;
import com.example.project.security.auth.GoogleIdentityVerifier.GoogleIdentity;
import com.example.project.security.token.LoginSessionRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/** 로그아웃하거나 비밀번호를 바꾸면 그 로그인의 재발급 토큰도 더는 쓸 수 없어야 한다. */
@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:refresh-revoke;MODE=Oracle;DB_CLOSE_DELAY=-1")
@AutoConfigureMockMvc
@ActiveProfiles("test")
class RefreshTokenRevokeTest {

    private static final String PASSWORD = "test-password-1";
    private static final AtomicLong SEQUENCE = new AtomicLong();

    private record Login(String access, String refresh) {
    }

    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper json;
    @Autowired private PasswordEncoder encoder;
    @Autowired private UsersRepository users;
    @Autowired private LoginSessionRepository loginSessions;
    @MockBean private GoogleIdentityVerifier identityVerifier;

    private String email;
    private Long userId;

    @BeforeEach
    void setUp() {
        email = saveUser(PASSWORD);
        userId = users.findByEmail(email).orElseThrow().getUserId();
    }

    @Test
    @DisplayName("로그아웃한 기기의 재발급 토큰은 거절하고, 다른 기기는 계속 재발급받는다")
    void logoutEndsOnlyThatDevice() throws Exception {
        Login phone = login();
        Login tablet = login();
        String phoneAccess = renewed(phone);

        logout(phoneAccess);

        assertThat(renewStatus(phone.refresh())).isEqualTo(401);
        assertThat(renewStatus(tablet.refresh())).isEqualTo(200);
    }

    @Test
    @DisplayName("비밀번호를 바꾸면 바꾼 기기만 남고 다른 기기는 재발급받지 못한다")
    void passwordChangeEndsOtherDevices() throws Exception {
        Login other = login();
        Login current = login();

        mvc.perform(json(post("/api/user/change-password"), Map.of("currentPassword", PASSWORD,
                        "newPassword", PASSWORD + "-new", "confirmationPassword", PASSWORD + "-new"))
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + current.access()))
                .andExpect(status().isOk());

        assertThat(renewStatus(other.refresh())).isEqualTo(401);
        assertThat(meStatus(current.access())).isEqualTo(200);
        assertThat(renewStatus(current.refresh())).isEqualTo(200);
    }

    @Test
    @DisplayName("접근 토큰으로는 재발급받지 못한다")
    void accessTokenCannotRenew() throws Exception {
        assertThat(renewStatus(login().access())).isEqualTo(401);
    }

    @Test
    @DisplayName("구글로 로그인한 뒤 로그아웃해도 재발급 토큰을 거절한다")
    void googleLogoutEndsRenewal() throws Exception {
        String googleEmail = saveUser(GoogleAccountMarker.VALUE);
        given(identityVerifier.verify("id-token")).willReturn(new GoogleIdentity(googleEmail, "구글"));
        JsonNode body = body(json(post("/api/auth/google/signin"), Map.of("idToken", "id-token")));
        Login login = new Login(body.get("token").textValue(), body.get("refresh_token").textValue());
        assertThat(renewStatus(login.refresh())).isEqualTo(200);

        logout(renewed(login));

        assertThat(renewStatus(login.refresh())).isEqualTo(401);
    }

    @Test
    @DisplayName("탈퇴하면 로그인 기록도 남지 않는다")
    void withdrawalLeavesNoLogin() throws Exception {
        login();
        Login current = login();

        mvc.perform(json(post("/api/user/delete"), Map.of("password", PASSWORD))
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + current.access())).andExpect(status().isOk());

        assertThat(renewStatus(current.refresh())).isEqualTo(401);
        assertThat(loginSessions.findAll()).noneMatch(session -> session.getUserId().equals(userId));
    }

    private Login login() throws Exception {
        JsonNode body = body(json(post("/api/v1/auth/authenticate"), Map.of("email", email, "password", PASSWORD)));
        return new Login(body.get("access_token").textValue(), body.get("refresh_token").textValue());
    }

    private String renewed(Login login) throws Exception {
        return body(renew(login.refresh())).get("access_token").textValue();
    }

    private void logout(String accessToken) throws Exception {
        mvc.perform(post("/api/v1/auth/logout").header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken))
                .andExpect(status().isOk());
        assertThat(meStatus(accessToken)).isEqualTo(401);
    }

    private int renewStatus(String token) throws Exception {
        return mvc.perform(renew(token)).andReturn().getResponse().getStatus();
    }

    private int meStatus(String token) throws Exception {
        return mvc.perform(get("/api/user/me").header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andReturn().getResponse().getStatus();
    }

    private static MockHttpServletRequestBuilder renew(String token) {
        return post("/api/v1/auth/refresh-token").header(HttpHeaders.AUTHORIZATION, "Bearer " + token);
    }

    private MockHttpServletRequestBuilder json(MockHttpServletRequestBuilder request, Object body) throws Exception {
        return request.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body));
    }

    private JsonNode body(MockHttpServletRequestBuilder request) throws Exception {
        return json.readTree(mvc.perform(request).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());
    }

    private String saveUser(String password) {
        String name = "revoke" + SEQUENCE.incrementAndGet();
        return users.save(Users.builder().nickname(name).email(name + "@example.com")
                .password(encoder.encode(password)).build()).getEmail();
    }
}
