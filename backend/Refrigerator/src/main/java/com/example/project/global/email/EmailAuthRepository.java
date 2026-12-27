package com.example.project.global.email;

import java.time.LocalDateTime;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import jakarta.persistence.LockModeType;

//EmailAuthRepository.java (Repository)
public interface EmailAuthRepository extends JpaRepository<EmailAuth, String> {
 void deleteByExpirationTimeBefore(LocalDateTime now);

    /** 틀린 횟수를 빠짐없이 세도록, 같은 이메일의 확인과 재발급을 한 건씩 처리한다. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select a from EmailAuth a where a.email = :email")
    Optional<EmailAuth> findForUpdate(@Param("email") String email);
}
