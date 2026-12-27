package com.example.project.global.email;

import java.time.LocalDate;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface EmailSendCountRepository extends JpaRepository<EmailSendCount, String> {

    boolean existsByIdAndSentCountGreaterThanEqual(String id, int max);

    /** 상한보다 적을 때만 하나 올린다. 확인과 더하기가 한 문장이라 동시에 불러도 상한을 넘지 않는다. */
    @Modifying
    @Query("update EmailSendCount c set c.sentCount = c.sentCount + 1 where c.id = :id and c.sentCount < :max")
    int increaseBelow(@Param("id") String id, @Param("max") int max);

    @Modifying
    @Query("delete from EmailSendCount c where c.day < :day")
    void deleteBefore(@Param("day") LocalDate day);
}
