package com.example.project.global.ai;

/** 외부 AI(Gemini, OCR)를 쓰지 못했다. 원인은 서버 로그에만 남기고 사용자에게는 정해진 문구를 보낸다. */
public class AiServiceException extends RuntimeException {

    public AiServiceException(String detail, Throwable cause) {
        super(detail, cause);
    }
}
