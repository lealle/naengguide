package com.example.project.global.email;

import java.time.LocalDate;

import org.springframework.data.domain.Persistable;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/** 하루 동안 한 주소로 보낸 인증번호 수. 요청한 접속 주소와 전체의 합계도 한 행씩 둔다. */
@Entity
@Table(name = "EMAIL_SEND_COUNTS", indexes = @Index(name = "IDX_EMAIL_SEND_DAY", columnList = "SEND_DAY"))
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class EmailSendCount implements Persistable<String> {

    /** 날짜:이메일. 접속 주소는 ip/주소, 전체는 * */
    @Id
    @Column(name = "SEND_KEY", length = 150)
    private String id;

    @Column(name = "SEND_DAY", nullable = false)
    private LocalDate day;

    @Column(name = "SENT_COUNT", nullable = false)
    private int sentCount;

    EmailSendCount(String id, LocalDate day) {
        this.id = id;
        this.day = day;
    }

    /** 새 행을 넣을 때만 save 를 쓴다. 이미 있으면 덮어쓰지 않고 실패해야 한다. */
    @Override
    public boolean isNew() {
        return true;
    }
}
