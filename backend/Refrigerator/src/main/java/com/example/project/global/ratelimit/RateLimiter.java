package com.example.project.global.ratelimit;

/**
 * 키(예: "receipt:7")별 횟수 제한. 지금 구현은 서버 메모리(Bucket4jRateLimiter).
 * 서버가 여러 대가 되면 Redis 기반 구현으로 바꿔야 한다(대수만큼 한도가 늘어남).
 */
public interface RateLimiter {

    Result tryAcquire(String policy, String key);

    /** allowed=false 이면 retryAfterSeconds 뒤에 다시 시도 가능. */
    record Result(boolean allowed, long retryAfterSeconds) {}
}
