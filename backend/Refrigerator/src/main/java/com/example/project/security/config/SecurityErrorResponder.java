package com.example.project.security.config;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.access.AccessDeniedHandler;

import com.example.project.global.GlobalExceptionHandler.ErrorResponse;
import com.fasterxml.jackson.databind.ObjectMapper;

import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;

/**
 * 보안 필터 단계(컨트롤러 도달 전)의 401/403 응답.
 * GlobalExceptionHandler 와 같은 에러 계약 JSON {success:false, code, message, traceId} 를 쓴다.
 * - 인증 없음(비로그인·깨진/만료 토큰) → 401 UNAUTHORIZED
 * - 인증은 됐지만 권한 부족 → 403 FORBIDDEN
 */
@Slf4j
final class SecurityErrorResponder {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private SecurityErrorResponder() {
    }

    static AuthenticationEntryPoint unauthorized() {
        return (request, response, e) -> write(response, HttpStatus.UNAUTHORIZED, "UNAUTHORIZED",
                "로그인이 필요합니다.", request.getRequestURI());
    }

    static AccessDeniedHandler forbidden() {
        return (request, response, e) -> write(response, HttpStatus.FORBIDDEN, "FORBIDDEN",
                "접근 권한이 없습니다.", request.getRequestURI());
    }

    private static void write(HttpServletResponse response, HttpStatus status, String code, String message,
            String uri) throws IOException {
        String traceId = UUID.randomUUID().toString().substring(0, 8);
        log.debug("[{}] {} {}", traceId, status.value(), uri);
        response.setStatus(status.value());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        MAPPER.writeValue(response.getOutputStream(),
                ErrorResponse.builder().success(false).code(code).message(message).traceId(traceId).build());
    }
}
