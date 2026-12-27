package com.example.project.global.email;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.Import;
import org.springframework.core.task.SyncTaskExecutor;
import org.springframework.core.task.TaskExecutor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.example.project.global.GlobalExceptionHandler;
import com.example.project.global.email.EmailSendLimiter.Limits;
import com.example.project.security.auth.SignupVerificationService;

/** 이메일 인증번호를 맞힐 때까지 넣거나 끝없이 보내지 못하는지, 실제 요청과 DB(H2)로 확인한다. */
@DataJpaTest(properties = {
        "verification.daily-limit.email-per-address=3",
        "verification.daily-limit.email-per-visitor=5",
        "verification.daily-limit.email-total=7"
})
@ActiveProfiles("test")
@Import(EmailCodeLimitTest.EmailBeans.class)
@Transactional(propagation = Propagation.NOT_SUPPORTED) // 실제 요청처럼 호출마다 커밋한다
class EmailCodeLimitTest {

    @TestConfiguration
    @ComponentScan("com.example.project.global.email")
    @Import(SignupVerificationService.class)
    static class EmailBeans {
        /** 비동기 발송을 같은 스레드에서 끝내, 결과를 기다리지 않고 확인한다. */
        @Bean
        TaskExecutor taskExecutor() {
            return new SyncTaskExecutor();
        }
    }

    private static final String EMAIL = "owner@example.com";
    private static final String WRONG = "wrong!";
    private static final String HOME = "203.0.113.7";
    private static final String OTHER = "198.51.100.9";

    @Autowired EmailAuthController controller;
    @Autowired EmailAuthService service;
    @Autowired EmailSendCountRepository counts;
    @Autowired PlatformTransactionManager transactionManager;
    @Autowired JdbcTemplate jdbc;
    @MockBean JavaMailSender mailSender;

    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.standaloneSetup(controller).setControllerAdvice(new GlobalExceptionHandler()).build();
    }

    @AfterEach
    void cleanUp() {
        jdbc.update("delete from email_auth");
        jdbc.update("delete from email_send_counts");
        jdbc.update("delete from signup_tickets");
    }

    @Test
    @DisplayName("인증번호를 5번 틀리면 맞는 번호도 받지 않는다")
    void codeIsLockedAfterFiveFailures() throws Exception {
        send(EMAIL, HOME).andExpect(status().isOk());
        for (int i = 0; i < 5; i++) {
            check(EMAIL, WRONG).andExpect(status().isOk()).andExpect(jsonPath("$.verified").value(false));
        }

        check(EMAIL, sentCode()).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("CODE_ATTEMPTS_EXCEEDED"))
                .andExpect(jsonPath("$.message").value("인증번호를 5번 틀렸습니다. 새 인증번호를 받아 주세요."));
    }

    @Test
    @DisplayName("4번 틀린 뒤에는 맞는 번호로 확인되고, 그 번호는 다시 쓸 수 없다")
    void correctCodeStillWorksBeforeTheLimit() throws Exception {
        send(EMAIL, HOME);
        String code = sentCode();
        for (int i = 0; i < 4; i++) {
            check(EMAIL, WRONG);
        }

        check(EMAIL, code).andExpect(status().isOk()).andExpect(jsonPath("$.verified").value(true));
        check(EMAIL, code).andExpect(status().isOk()).andExpect(jsonPath("$.verified").value(false));
    }

    @Test
    @DisplayName("동시에 여러 번호를 넣어도 확인하는 횟수는 5번을 넘지 않는다")
    void parallelGuessesShareTheLimit() throws Exception {
        send(EMAIL, HOME);
        ExecutorService pool = Executors.newFixedThreadPool(8);
        List<Callable<Integer>> guesses = new ArrayList<>();
        for (int i = 0; i < 24; i++) {
            guesses.add(() -> check(EMAIL, WRONG).andReturn().getResponse().getStatus());
        }
        List<Integer> results = new ArrayList<>();
        for (Future<Integer> result : pool.invokeAll(guesses)) {
            results.add(result.get());
        }
        pool.shutdown();

        assertThat(results).filteredOn(status -> status == 200).hasSize(5);
        assertThat(results).filteredOn(status -> status == 400).hasSize(19);
    }

    @Test
    @DisplayName("1분 안에 다시 요청하면 거절하고, 1분이 지나 받은 새 번호는 틀린 횟수가 0부터다")
    void newCodeIsSentOncePerMinute() throws Exception {
        send(EMAIL, HOME);
        String first = sentCode();
        for (int i = 0; i < 5; i++) {
            check(EMAIL, WRONG);
        }

        send(EMAIL, HOME).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("CODE_REQUESTED_TOO_SOON"))
                .andExpect(jsonPath("$.message").value("인증번호를 방금 보냈습니다. 1분 뒤에 다시 요청해 주세요."));
        assertThat(sentCode()).isEqualTo(first);
        verify(mailSender, times(1)).send(any(SimpleMailMessage.class));

        aMinuteLater();
        send(EMAIL, HOME).andExpect(status().isOk());
        check(EMAIL, sentCode()).andExpect(status().isOk()).andExpect(jsonPath("$.verified").value(true));
    }

    @Test
    @DisplayName("이메일 하나의 하루 상한을 넘으면 429 로 거절한다. 대소문자와 공백이 달라도 같은 주소다")
    void oneAddressHasADailyLimit() throws Exception {
        for (String spelling : List.of(EMAIL, " Owner@Example.com ", "OWNER@example.com")) {
            send(spelling, HOME).andExpect(status().isOk());
            aMinuteLater();
        }

        send(EMAIL, OTHER).andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value("DAILY_CODE_LIMIT"))
                .andExpect(jsonPath("$.message").value("오늘 받을 수 있는 인증번호를 모두 사용했습니다. 내일 다시 시도해 주세요."));
        verify(mailSender, times(3)).send(any(SimpleMailMessage.class));
    }

    @Test
    @DisplayName("한 접속 주소가 이메일을 바꿔 가며 불러도 전체 상한을 다 쓰지 못한다")
    void oneVisitorCannotUseUpTheTotal() throws Exception {
        for (int i = 1; i <= 5; i++) {
            send("user" + i + "@example.com", HOME).andExpect(status().isOk());
        }

        send("user6@example.com", HOME).andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value("VISITOR_CODE_LIMIT"));
        send("user6@example.com", OTHER).andExpect(status().isOk());
    }

    @Test
    @DisplayName("하루 전체 상한을 넘으면 거절하고, 새 주소로 불러도 행이 늘지 않는다")
    void totalLimitCoversEveryAddress() throws Exception {
        for (int i = 1; i <= 7; i++) {
            send("user" + i + "@example.com", i <= 4 ? HOME : OTHER).andExpect(status().isOk());
        }
        long rows = countRows();

        for (int i = 0; i < 5; i++) {
            send("new" + i + "@example.com", "192.0.2." + i).andExpect(status().isTooManyRequests())
                    .andExpect(jsonPath("$.code").value("TOTAL_CODE_LIMIT"))
                    .andExpect(jsonPath("$.message").value("오늘은 인증번호를 더 보낼 수 없습니다. 내일 다시 시도해 주세요."));
        }

        assertThat(countRows()).isEqualTo(rows);
    }

    @Test
    @DisplayName("한국 시간 자정이 지나면 다시 보낼 수 있다")
    void limitResetsAtMidnightInKorea() {
        EmailSendLimiter beforeMidnight = limiterAt("2026-12-27T14:59:59Z");
        beforeMidnight.count(EMAIL, HOME);
        assertThatThrownBy(() -> beforeMidnight.count(EMAIL, HOME)).isInstanceOf(EmailSendLimitException.class);

        limiterAt("2026-12-27T15:00:00Z").count(EMAIL, HOME);
    }

    @Test
    @DisplayName("이메일 형식이 아니면 보내지도 세지도 않는다")
    void malformedAddressesAreRefused() throws Exception {
        for (String address : List.of("owner", "a b@example.com", "owner@example", "@example.com", "")) {
            send(address, HOME).andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.message").value("이메일 주소를 확인해 주세요."));
        }

        verify(mailSender, never()).send(any(SimpleMailMessage.class));
        assertThat(countRows()).isZero();
    }

    @Test
    @DisplayName("매시간 정리할 때 지난 날짜의 횟수만 지운다")
    void cleanupKeepsToday() throws Exception {
        send(EMAIL, HOME);
        long today = countRows();
        jdbc.update("insert into email_send_counts(send_key, send_day, sent_count) values ('old', current_date - 2, 3)");

        service.cleanupExpiredAuth();

        assertThat(countRows()).isEqualTo(today);
    }

    private EmailSendLimiter limiterAt(String instant) {
        return new EmailSendLimiter(counts, transactionManager, new Limits(1, 5, 7),
                Clock.fixed(Instant.parse(instant), ZoneId.of("Asia/Seoul")));
    }

    private ResultActions send(String email, String visitor) throws Exception {
        return mvc.perform(post("/api/auth/email-request").param("email", email).with(request -> {
            request.setRemoteAddr(visitor);
            return request;
        }));
    }

    private ResultActions check(String email, String code) throws Exception {
        return mvc.perform(post("/api/auth/email-verify").param("email", email).param("code", code));
    }

    private String sentCode() {
        return jdbc.queryForObject("select auth_code from email_auth where email = ?", String.class, EMAIL);
    }

    private void aMinuteLater() {
        jdbc.update("update email_auth set expiration_time = dateadd('SECOND', -61, expiration_time)");
    }

    private long countRows() {
        return jdbc.queryForObject("select count(*) from email_send_counts", Long.class);
    }
}
