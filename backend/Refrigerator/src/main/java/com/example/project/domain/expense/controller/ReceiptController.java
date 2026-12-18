package com.example.project.domain.expense.controller;

import com.example.project.domain.expense.service.ReceiptService;
import com.example.project.global.ratelimit.RateLimiter;
import com.example.project.member.domain.Users;
import lombok.RequiredArgsConstructor;
import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/receipt")
@RequiredArgsConstructor
public class ReceiptController {

    private final ReceiptService receiptService;
    private final RateLimiter rateLimiter;

    /**
     * 영수증 사진을 업로드하여 지출 내역을 자동 생성합니다.
     */
    @PostMapping("/upload")
    public ResponseEntity<?> uploadReceipt(
            @RequestParam("file") MultipartFile file,
            @AuthenticationPrincipal Users user // 현재 로그인한 유저 정보
    ) {
        // 영수증 분석은 OCR·Gemini 유료 호출이라 사용자별 한도(app.rate-limit.receipt.*)를 둔다.
        RateLimiter.Result limit = rateLimiter.tryAcquire("receipt", String.valueOf(user.getUserId()));
        if (!limit.allowed()) {
            return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
                    .header("Retry-After", String.valueOf(limit.retryAfterSeconds()))
                    .body(Map.of(
                            "success", false,
                            "code", "TOO_MANY_REQUESTS",
                            "message", "영수증 분석 요청이 너무 많습니다. 잠시 후 다시 시도해 주세요.",
                            "retryAfterSeconds", limit.retryAfterSeconds()));
        }
        Long expenseId = receiptService.processReceiptImage(file, user.getUserId());
        return ResponseEntity.ok(expenseId);
    }
}