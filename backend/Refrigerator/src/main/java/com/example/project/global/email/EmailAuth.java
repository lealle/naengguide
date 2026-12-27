package com.example.project.global.email;

import java.time.Duration;
import java.time.LocalDateTime;

import com.example.project.global.exception.CustomException;

import jakarta.persistence.*;
import lombok.*;

/** 메일로 보내는 여섯 자리 인증번호. 번호 하나에 5번까지만 틀릴 수 있고, 새 번호는 1분에 한 번만 보낸다. */
@Entity
@Table(name = "email_auth", indexes = @Index(name = "idx_email_auth_expiration", columnList = "expirationTime"))
@Getter @Setter
@NoArgsConstructor
public class EmailAuth {

    private static final int MAX_FAILURES = 5;
    private static final Duration VALID_FOR = Duration.ofMinutes(5);
    private static final Duration REISSUE_INTERVAL = Duration.ofMinutes(1);

    @Id
    private String email;

    @Column(nullable = false, length = 6)
    private String authCode;

    @Column(nullable = false)
    private LocalDateTime expirationTime;

    /** 이 번호를 틀린 횟수. 열이 생기기 전에 저장된 행은 null 이고 0 으로 본다. */
    @Column(name = "FAILED_ATTEMPTS")
    private Integer failedAttempts;

    public void issue(String code) {
        authCode = code;
        expirationTime = LocalDateTime.now().plus(VALID_FOR);
        failedAttempts = 0;
    }

    public boolean issuedWithinInterval() {
        return expirationTime != null
                && expirationTime.minus(VALID_FOR).plus(REISSUE_INTERVAL).isAfter(LocalDateTime.now());
    }

    /** 번호를 확인하고, 틀리면 횟수를 센다. 다 쓴 번호는 맞게 넣어도 거절한다. */
    public boolean matches(String input) {
        if (LocalDateTime.now().isAfter(expirationTime)) {
            return false;
        }
        int failures = failedAttempts == null ? 0 : failedAttempts;
        if (failures >= MAX_FAILURES) {
            throw new CustomException("인증번호를 " + MAX_FAILURES + "번 틀렸습니다. 새 인증번호를 받아 주세요.",
                    "CODE_ATTEMPTS_EXCEEDED");
        }
        if (authCode.equals(input)) {
            return true;
        }
        failedAttempts = failures + 1;
        return false;
    }
}