package com.example.project.member.repository;

import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import com.example.project.member.domain.Users;

import jakarta.persistence.LockModeType;

@Repository
public interface UsersRepository extends JpaRepository<Users, Long>{

	public Optional<Users> findByEmail(String username);

	public Optional<Users> findByUserId(Long userId);

	/** 탈퇴를 회원마다 한 번만 처리하려고 회원 행을 잠그고 조회 */
	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("SELECT u FROM Users u WHERE u.userId = :userId")
	Optional<Users> findByUserIdForUpdate(@Param("userId") Long userId);

	public boolean existsByNickname(String nickname);

}
