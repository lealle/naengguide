package com.example.project.security.token;

import java.time.LocalDateTime;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import jakarta.persistence.LockModeType;

public interface LoginSessionRepository extends JpaRepository<LoginSession, String> {

    /** 재발급과 로그아웃이 겹쳐도 로그아웃한 뒤에 새 토큰이 남지 않도록 한 건씩 처리한다. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from LoginSession s where s.id = :id")
    Optional<LoginSession> findForUpdate(@Param("id") String id);

    @Modifying
    @Query("delete from LoginSession s where s.id = :id")
    void deleteSession(@Param("id") String id);

    @Modifying
    @Query("delete from LoginSession s where s.userId = :userId")
    void deleteAllOfUser(@Param("userId") Long userId);

    @Modifying
    @Query("delete from LoginSession s where s.userId = :userId and s.id <> :keptId")
    void deleteOthersOfUser(@Param("userId") Long userId, @Param("keptId") String keptId);

    @Modifying
    @Query("delete from LoginSession s where s.userId = :userId and s.expiresAt < :now")
    void deleteExpiredOfUser(@Param("userId") Long userId, @Param("now") LocalDateTime now);
}
