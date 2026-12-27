package com.example.project.global;

import java.util.NoSuchElementException;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingPathVariableException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.support.MissingServletRequestPartException;
import org.springframework.web.servlet.NoHandlerFoundException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import com.example.project.global.ai.AiServiceException;
import com.example.project.global.email.EmailSendLimitException;
import com.example.project.global.exception.CustomException;

import jakarta.persistence.EntityNotFoundException;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.extern.slf4j.Slf4j;

/**
 * 에러 응답 표 (세 저장소 공통 계획 FIX-PLAN 유형 D).
 *
 * | 예외                                                    | 상태 | code                  | message            |
 * |---------------------------------------------------------|------|-----------------------|--------------------|
 * | 검증 실패·깨진 JSON·필수값 누락·타입 오류                  | 400  | INVALID_REQUEST       | 고정 문구(+필드명)   |
 * | CustomException                                         | 400  | 예외의 code           | 예외 메시지(도메인)   |
 * | EmailSendLimitException                                 | 429  | 예외의 code           | 예외 메시지(도메인)   |
 * | 도메인 코드가 직접 던진 RuntimeException/IllegalArgument/IllegalState | 400 | BAD_REQUEST | 예외 메시지(도메인) |
 * | AuthenticationException                                 | 401  | UNAUTHORIZED          | 고정 문구           |
 * | AccessDeniedException                                   | 403  | FORBIDDEN             | 예외 메시지(도메인)   |
 * | 없는 경로·EntityNotFoundException·NoSuchElementException(orElseThrow) | 404 | NOT_FOUND | 고정 문구/도메인 |
 * | 지원 안 하는 메서드·미디어 타입                             | 405/415 | METHOD_NOT_ALLOWED / UNSUPPORTED_MEDIA_TYPE | 고정 문구 |
 * | AiServiceException                                      | 503  | AI_UNAVAILABLE        | 고정 문구, 외부 응답 금지 |
 * | 그 외 모든 예외(NPE, DB 예외 등)                           | 500  | INTERNAL_SERVER_ERROR | 고정 문구, 내부 메시지 금지 |
 *
 * 모든 응답은 JSON {success:false, code, message, traceId}. traceId 는 서버 로그와 맞춰 보기 위한 값.
 */
@Slf4j
@RestControllerAdvice
public class GlobalExceptionHandler {

    // ---------- 400: 요청 형식 ----------
    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ErrorResponse> handleNotValid(MethodArgumentNotValidException e) {
        String fields = e.getBindingResult().getFieldErrors().stream()
                .map(f -> f.getField() + ": " + f.getDefaultMessage())
                .collect(Collectors.joining(", "));
        return respond(HttpStatus.BAD_REQUEST, "INVALID_REQUEST", "입력값이 올바르지 않습니다. " + fields, e, false);
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ErrorResponse> handleNotReadable(HttpMessageNotReadableException e) {
        // Jackson 파싱 메시지는 내부 정보라 내보내지 않는다.
        return respond(HttpStatus.BAD_REQUEST, "INVALID_REQUEST", "요청 본문을 읽을 수 없습니다. JSON 형식을 확인해 주세요.", e, false);
    }

    @ExceptionHandler({ MissingServletRequestParameterException.class, MissingServletRequestPartException.class })
    public ResponseEntity<ErrorResponse> handleMissing(Exception e) {
        String name = (e instanceof MissingServletRequestParameterException p) ? p.getParameterName()
                : ((MissingServletRequestPartException) e).getRequestPartName();
        return respond(HttpStatus.BAD_REQUEST, "INVALID_REQUEST", "필수 값이 없습니다: " + name, e, false);
    }

    /** 경로 변수 값이 변환 후 null(형식 오류)이면 클라이언트 잘못 → 400. 매핑 자체에 변수가 없으면 서버 설정 오류 → 500. */
    @ExceptionHandler(MissingPathVariableException.class)
    public ResponseEntity<ErrorResponse> handleMissingPathVariable(MissingPathVariableException e) {
        if (e.isMissingAfterConversion()) {
            return respond(HttpStatus.BAD_REQUEST, "INVALID_REQUEST", "값의 형식이 올바르지 않습니다: " + e.getVariableName(), e, false);
        }
        return internal(e);
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<ErrorResponse> handleTypeMismatch(MethodArgumentTypeMismatchException e) {
        return respond(HttpStatus.BAD_REQUEST, "INVALID_REQUEST", "값의 형식이 올바르지 않습니다: " + e.getName(), e, false);
    }

    // ---------- 400: 도메인 규칙 (메시지는 도메인 코드가 쓴 사용자용 문장) ----------
    @ExceptionHandler(CustomException.class)
    public ResponseEntity<ErrorResponse> handleCustomException(CustomException e) {
        return respond(HttpStatus.BAD_REQUEST, e.getCode(), e.getMessage(), e, false);
    }

    @ExceptionHandler(EmailSendLimitException.class)
    public ResponseEntity<ErrorResponse> handleEmailSendLimit(EmailSendLimitException e) {
        return respond(HttpStatus.TOO_MANY_REQUESTS, e.getCode(), e.getMessage(), e, false);
    }

    @ExceptionHandler({ IllegalArgumentException.class, IllegalStateException.class })
    public ResponseEntity<ErrorResponse> handleIllegal(RuntimeException e) {
        return respond(HttpStatus.BAD_REQUEST, "BAD_REQUEST", e.getMessage(), e, false);
    }

    /**
     * RuntimeException 은 "도메인 코드가 new RuntimeException(메시지) 로 직접 던진 것"만 400.
     * NPE·DB 예외 같은 하위 클래스는 내부 메시지를 담고 있어 500 으로 보낸다.
     */
    @ExceptionHandler(RuntimeException.class)
    public ResponseEntity<ErrorResponse> handleRuntime(RuntimeException e) {
        if (e.getClass() == RuntimeException.class) {
            return respond(HttpStatus.BAD_REQUEST, "BAD_REQUEST", e.getMessage(), e, false);
        }
        return internal(e);
    }

    // ---------- 401 / 403 ----------
    @ExceptionHandler(AuthenticationException.class)
    public ResponseEntity<ErrorResponse> handleAuthentication(AuthenticationException e) {
        return respond(HttpStatus.UNAUTHORIZED, "UNAUTHORIZED", "로그인이 필요합니다.", e, false);
    }

    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<ErrorResponse> handleAccessDenied(AccessDeniedException e) {
        return respond(HttpStatus.FORBIDDEN, "FORBIDDEN", e.getMessage(), e, false);
    }

    // ---------- 404 / 405 / 415 ----------
    @ExceptionHandler({ NoResourceFoundException.class, NoHandlerFoundException.class })
    public ResponseEntity<ErrorResponse> handleNoResource(Exception e) {
        return respond(HttpStatus.NOT_FOUND, "NOT_FOUND", "요청한 경로를 찾을 수 없습니다.", e, false);
    }

    /** Optional.orElseThrow() 가 던지는 예외. 조회 대상이 없을 때라 404. */
    @ExceptionHandler(NoSuchElementException.class)
    public ResponseEntity<ErrorResponse> handleNoSuchElement(NoSuchElementException e) {
        return respond(HttpStatus.NOT_FOUND, "NOT_FOUND", "요청한 데이터를 찾을 수 없습니다.", e, false);
    }

    @ExceptionHandler(EntityNotFoundException.class)
    public ResponseEntity<ErrorResponse> handleNotFound(EntityNotFoundException e) {
        return respond(HttpStatus.NOT_FOUND, "NOT_FOUND", e.getMessage(), e, false);
    }

    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public ResponseEntity<ErrorResponse> handleMethod(HttpRequestMethodNotSupportedException e) {
        return respond(HttpStatus.METHOD_NOT_ALLOWED, "METHOD_NOT_ALLOWED", "지원하지 않는 요청 방식입니다.", e, false);
    }

    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    public ResponseEntity<ErrorResponse> handleMediaType(HttpMediaTypeNotSupportedException e) {
        return respond(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "UNSUPPORTED_MEDIA_TYPE", "지원하지 않는 콘텐츠 형식입니다.", e, false);
    }

    // ---------- 503 ----------
    @ExceptionHandler(AiServiceException.class)
    public ResponseEntity<ErrorResponse> handleAiService(AiServiceException e) {
        return respond(HttpStatus.SERVICE_UNAVAILABLE, "AI_UNAVAILABLE",
                "AI 분석을 쓸 수 없습니다. 잠시 후 다시 시도해 주세요.", e, true);
    }

    // ---------- 500 ----------
    @ExceptionHandler(Exception.class)
    public ResponseEntity<ErrorResponse> handleException(Exception e) {
        return internal(e);
    }

    private ResponseEntity<ErrorResponse> internal(Exception e) {
        return respond(HttpStatus.INTERNAL_SERVER_ERROR, "INTERNAL_SERVER_ERROR", "서버 내부 오류가 발생했습니다.", e, true);
    }

    private ResponseEntity<ErrorResponse> respond(HttpStatus status, String code, String message, Exception e,
            boolean serverError) {
        String traceId = UUID.randomUUID().toString().substring(0, 8);
        if (serverError) {
            // 원인은 서버 로그에만 남긴다(응답에는 traceId 만).
            log.error("[{}] {} {}", traceId, e.getClass().getSimpleName(), e.getMessage(), e);
        } else {
            log.debug("[{}] {} {} - {}", traceId, status.value(), e.getClass().getSimpleName(), e.getMessage());
        }
        String safeMessage = (message == null || message.isBlank()) ? status.getReasonPhrase() : message;
        return ResponseEntity.status(status)
                .body(ErrorResponse.builder().success(false).code(code).message(safeMessage).traceId(traceId).build());
    }

    // -------------------------------
    // 에러 응답 공통 구조
    // -------------------------------
    @Data
    @Builder
    @AllArgsConstructor
    public static class ErrorResponse {
        private boolean success;
        private String message;
        private String code;
        private String traceId;
    }
}
