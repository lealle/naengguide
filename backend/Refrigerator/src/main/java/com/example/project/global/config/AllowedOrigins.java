package com.example.project.global.config;

import java.util.Arrays;
import java.util.List;

import org.springframework.core.env.Environment;

/**
 * 실제로 적용할 허용 출처 목록.
 * - app.cors.allowed-origins 가 있으면 그대로.
 * - 비어 있고 prod 프로필이면 기동 실패(운영 주소를 반드시 적게 한다).
 * - 비어 있고 그 외 프로필(local·dev·test·기본)이면 로컬 주소만.
 * - "*" 는 어떤 경우에도 거부(credentials 와 함께 쓰면 모든 사이트가 로그인 쿠키·토큰으로 요청 가능).
 */
public record AllowedOrigins(List<String> patterns) {

    static final List<String> LOCAL_DEFAULTS = List.of("http://localhost:*", "http://127.0.0.1:*");
    static final String PROD_PROFILE = "prod";

    public static AllowedOrigins resolve(CorsProperties props, Environment env) {
        List<String> configured = (props.getAllowedOrigins() == null ? List.<String>of() : props.getAllowedOrigins())
                .stream().map(String::trim).filter(s -> !s.isEmpty()).toList();
        if (configured.contains("*")) {
            throw new IllegalStateException("app.cors.allowed-origins 에 \"*\" 는 쓸 수 없습니다. 허용할 주소를 적어 주세요.");
        }
        if (!configured.isEmpty()) {
            return new AllowedOrigins(configured);
        }
        if (Arrays.asList(env.getActiveProfiles()).contains(PROD_PROFILE)) {
            throw new IllegalStateException("prod 프로필에서는 app.cors.allowed-origins 가 필수입니다(운영 웹 주소).");
        }
        return new AllowedOrigins(LOCAL_DEFAULTS);
    }

    public String[] asArray() {
        return patterns.toArray(String[]::new);
    }
}
