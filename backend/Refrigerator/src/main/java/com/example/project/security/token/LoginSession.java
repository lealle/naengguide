package com.example.project.security.token;

import java.time.LocalDateTime;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 기기 하나의 로그인. 재발급 토큰의 jti 가 이 번호이고, 행이 있는 동안만 재발급할 수 있다.
 * 로그아웃하면 행을 지운다.
 */
@Entity
@Table(name = "LOGIN_SESSIONS", indexes = @Index(name = "IDX_LOGIN_SESSIONS_USER", columnList = "USER_ID"))
@Getter
@AllArgsConstructor
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class LoginSession {

    @Id
    @Column(name = "SESSION_ID", length = 36)
    private String id;

    @Column(name = "USER_ID", nullable = false)
    private Long userId;

    @Column(name = "EXPIRES_AT", nullable = false)
    private LocalDateTime expiresAt;
}
