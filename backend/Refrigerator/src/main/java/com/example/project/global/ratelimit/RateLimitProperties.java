package com.example.project.global.ratelimit;

import java.time.Duration;
import java.util.HashMap;
import java.util.Map;

import org.springframework.boot.context.properties.ConfigurationProperties;

import lombok.Getter;
import lombok.Setter;

/**
 * app.rate-limit.<정책>.capacity / period.
 * 예) app.rate-limit.receipt.capacity=10, app.rate-limit.receipt.period=PT1H
 */
@Getter
@Setter
@ConfigurationProperties(prefix = "app.rate-limit")
public class RateLimitProperties {

    private Map<String, Policy> policies = new HashMap<>();

    /** 영수증 분석(Clova OCR + Gemini 유료 호출): 기본 1시간 10회 */
    private Policy receipt = new Policy(10, Duration.ofHours(1));

    public Policy policy(String name) {
        if ("receipt".equals(name)) return receipt;
        Policy p = policies.get(name);
        if (p == null) throw new IllegalArgumentException("정의되지 않은 횟수 제한 정책: " + name);
        return p;
    }

    @Getter
    @Setter
    public static class Policy {
        private long capacity;
        private Duration period;

        public Policy() {}

        public Policy(long capacity, Duration period) {
            this.capacity = capacity;
            this.period = period;
        }
    }
}
