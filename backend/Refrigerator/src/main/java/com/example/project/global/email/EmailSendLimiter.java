package com.example.project.global.email;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import lombok.extern.slf4j.Slf4j;

/**
 * 인증번호를 하루에 보내는 횟수를 제한한다. 남의 메일함을 채우거나 메일 발송량을 다 쓰지 못하게 한다.
 * 이메일마다 하나, 이메일을 바꿔 가며 부르는 것을 막는 접속 주소별 상한과 전체 상한을 둔다. 하루는 한국 시간 자정에 바뀐다.
 */
@Slf4j
@Component
public class EmailSendLimiter {

    record Limits(int perAddress, int perVisitor, int total) {
    }

    private record Counter(String key, int max, String code, String message) {
    }

    private static final String TOTAL = "*";
    private static final String VISITOR = "ip/";

    private final EmailSendCountRepository counts;
    private final TransactionTemplate newTransaction;
    private final Limits limits;
    private final Clock clock;

    @Autowired
    public EmailSendLimiter(EmailSendCountRepository counts, PlatformTransactionManager transactionManager,
            @Value("${verification.daily-limit.email-per-address:10}") int perAddress,
            @Value("${verification.daily-limit.email-per-visitor:50}") int perVisitor,
            @Value("${verification.daily-limit.email-total:500}") int total) {
        this(counts, transactionManager, new Limits(perAddress, perVisitor, total), Clock.system(ZoneId.of("Asia/Seoul")));
    }

    EmailSendLimiter(EmailSendCountRepository counts, PlatformTransactionManager transactionManager, Limits limits, Clock clock) {
        this.counts = counts;
        this.newTransaction = new TransactionTemplate(transactionManager);
        this.newTransaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.limits = limits;
        this.clock = clock;
    }

    /**
     * 보내기 전에 한 번으로 센다. 상한을 넘으면 예외를 던지고 횟수는 그대로 둔다. 발송에 실패해도 되돌리지 않는다.
     *
     * @param visitor 요청한 쪽의 접속 주소({@link VisitorAddress}). 알 수 없으면 null
     */
    public void count(String email, String visitor) {
        LocalDate today = LocalDate.now(clock);
        List<Counter> counters = new ArrayList<>();
        counters.add(new Counter(today + ":" + email, limits.perAddress(), "DAILY_CODE_LIMIT",
                "오늘 받을 수 있는 인증번호를 모두 사용했습니다. 내일 다시 시도해 주세요."));
        if (visitor != null) {
            counters.add(new Counter(today + ":" + VISITOR + visitor, limits.perVisitor(), "VISITOR_CODE_LIMIT",
                    "지금 연결한 인터넷에서 오늘 받을 수 있는 인증번호를 모두 사용했습니다. 내일 다시 시도하거나 다른 인터넷에 연결해 주세요."));
        }
        counters.add(new Counter(today + ":" + TOTAL, limits.total(), "TOTAL_CODE_LIMIT",
                "오늘은 인증번호를 더 보낼 수 없습니다. 내일 다시 시도해 주세요."));

        // 이미 다 썼으면 행을 만들기 전에 거절한다. 이메일을 바꿔 부를 때마다 행이 쌓이지 않게 한다.
        for (Counter counter : counters) {
            if (counts.existsByIdAndSentCountGreaterThanEqual(counter.key(), counter.max())) {
                throw refused(counter);
            }
        }
        counters.forEach(counter -> createIfAbsent(counter.key(), today));
        newTransaction.executeWithoutResult(status -> {
            for (Counter counter : counters) {
                if (counts.increaseBelow(counter.key(), counter.max()) == 0) {
                    throw refused(counter);
                }
            }
        });
    }

    public void deletePastDays() {
        newTransaction.executeWithoutResult(status -> counts.deleteBefore(LocalDate.now(clock)));
    }

    private static EmailSendLimitException refused(Counter counter) {
        if (!counter.code().equals("DAILY_CODE_LIMIT")) { // 받는 사람 한 명의 상한은 평소에도 걸린다
            log.warn("인증번호 하루 상한에 도달해 보내지 않음 code={} max={}", counter.code(), counter.max());
        }
        return new EmailSendLimitException(counter.message(), counter.code());
    }

    private void createIfAbsent(String key, LocalDate day) {
        if (!counts.existsById(key)) {
            try {
                newTransaction.executeWithoutResult(status -> counts.saveAndFlush(new EmailSendCount(key, day)));
            } catch (DataIntegrityViolationException e) {
                log.debug("같은 순간의 다른 요청이 먼저 만든 행을 쓴다");
            }
        }
    }
}
