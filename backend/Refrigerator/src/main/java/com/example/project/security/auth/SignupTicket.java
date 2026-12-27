package com.example.project.security.auth;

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

/** 이메일을 인증한 사람에게 주는 가입용 확인값. 이메일마다 마지막 하나만 쓸 수 있고, 가입하면 지운다. */
@Entity
@Table(name = "SIGNUP_TICKETS", indexes = @Index(name = "IDX_SIGNUP_TICKETS_EXPIRES", columnList = "EXPIRES_AT"))
@Getter
@AllArgsConstructor(access = AccessLevel.PACKAGE)
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class SignupTicket {

    @Id
    @Column(name = "EMAIL", length = 100)
    private String email;

    /** 확인값의 SHA-256. 원래 값은 저장하지 않는다. */
    @Column(name = "TOKEN_HASH", nullable = false, length = 64)
    private String tokenHash;

    @Column(name = "EXPIRES_AT", nullable = false)
    private LocalDateTime expiresAt;
}
