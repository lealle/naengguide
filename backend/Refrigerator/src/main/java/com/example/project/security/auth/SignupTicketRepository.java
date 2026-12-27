package com.example.project.security.auth;

import java.time.LocalDateTime;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import jakarta.persistence.LockModeType;

public interface SignupTicketRepository extends JpaRepository<SignupTicket, String> {

    /** 같은 이메일의 가입을 한 건씩 처리해, 확인값을 두 번 쓰지 못하게 한다. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select t from SignupTicket t where t.email = :email")
    Optional<SignupTicket> findForUpdate(@Param("email") String email);

    @Modifying
    @Query("delete from SignupTicket t where t.expiresAt < :now")
    void deleteExpired(@Param("now") LocalDateTime now);
}
