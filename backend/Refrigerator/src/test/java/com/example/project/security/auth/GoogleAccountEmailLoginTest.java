package com.example.project.security.auth;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import com.example.project.member.domain.Users;
import com.example.project.member.repository.UsersRepository;

/** 저장된 구글 계정에 이메일 로그인 API 로 들어갈 수 있는지 실제 보안 설정과 H2 로 확인한다. */
@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:google-account;MODE=Oracle;DB_CLOSE_DELAY=-1")
@AutoConfigureMockMvc
@ActiveProfiles("test")
class GoogleAccountEmailLoginTest {

    @Autowired private MockMvc mvc;
    @Autowired private UsersRepository usersRepository;
    @Autowired private PasswordEncoder passwordEncoder;

    @Test
    void 구글_계정_구분값을_비밀번호로_보내면_401() throws Exception {
        usersRepository.save(Users.builder().nickname("google").email("google@test")
                .password(passwordEncoder.encode("google_oauth_user_no_password")).build());

        mvc.perform(post("/api/v1/auth/authenticate").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"google@test\",\"password\":\"google_oauth_user_no_password\"}"))
                .andExpect(status().isUnauthorized());
    }
}
