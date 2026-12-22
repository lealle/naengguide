package com.example.project.global.ratelimit;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.stereotype.Component;

import io.github.bucket4j.Bandwidth;
import io.github.bucket4j.Bucket;
import io.github.bucket4j.ConsumptionProbe;
import lombok.RequiredArgsConstructor;

/**
 * 서버 메모리 토큰 버킷. 정책 capacity 개를 period 동안 고르게 다시 채운다(refillGreedy).
 * 서버 재시작 시 초기화되고, 서버가 여러 대면 대수만큼 한도가 늘어난다 → 그때는 Redis 구현 필요.
 */
@Component
@RequiredArgsConstructor
@EnableConfigurationProperties(RateLimitProperties.class)
public class Bucket4jRateLimiter implements RateLimiter {

    private final RateLimitProperties properties;
    private final Map<String, Bucket> buckets = new ConcurrentHashMap<>();

    @Override
    public Result tryAcquire(String policy, String key) {
        Bucket bucket = buckets.computeIfAbsent(policy + ":" + key, k -> newBucket(properties.policy(policy)));
        ConsumptionProbe probe = bucket.tryConsumeAndReturnRemaining(1);
        if (probe.isConsumed()) {
            return new Result(true, 0);
        }
        long seconds = Math.max(1, TimeUnit.NANOSECONDS.toSeconds(probe.getNanosToWaitForRefill()));
        return new Result(false, seconds);
    }

    private static Bucket newBucket(RateLimitProperties.Policy p) {
        return Bucket.builder()
                .addLimit(Bandwidth.builder().capacity(p.getCapacity()).refillGreedy(p.getCapacity(), p.getPeriod()).build())
                .build();
    }
}
