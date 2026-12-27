package com.example.project.security.auth;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.HexFormat;
import java.util.function.Supplier;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.example.project.global.exception.CustomException;

import lombok.RequiredArgsConstructor;

/** 가입할 때 이메일을 정말 인증했는지 서버에서 확인한다. */
@Service
@RequiredArgsConstructor
public class SignupVerificationService {

    private static final Duration VALID_FOR = Duration.ofMinutes(30);

    private final SignupTicketRepository tickets;
    private final SecureRandom secureRandom = new SecureRandom();

    /** 이메일 인증에 성공한 뒤 부른다. 돌려준 값을 가입 요청에 함께 보내야 가입할 수 있다. */
    @Transactional
    public String issue(String email) {
        byte[] random = new byte[32];
        secureRandom.nextBytes(random);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(random);
        tickets.save(new SignupTicket(email, hash(token), LocalDateTime.now().plus(VALID_FOR)));
        return token;
    }

    /** 확인값을 지우고 가입을 진행한다. 가입이 실패하면 확인값도 되돌아와 다시 시도할 수 있다. */
    @Transactional
    public <T> T useTicket(String email, String token, Supplier<T> signup) {
        SignupTicket ticket = tickets.findForUpdate(email)
                .filter(saved -> token != null && saved.getTokenHash().equals(hash(token)))
                .filter(saved -> saved.getExpiresAt().isAfter(LocalDateTime.now()))
                .orElseThrow(() -> new CustomException("이메일 인증을 다시 해 주세요.", "EMAIL_NOT_VERIFIED"));
        tickets.delete(ticket);
        return signup.get();
    }

    @Scheduled(cron = "0 0 * * * *")
    @Transactional
    public void deleteExpired() {
        tickets.deleteExpired(LocalDateTime.now());
    }

    private static String hash(String token) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
