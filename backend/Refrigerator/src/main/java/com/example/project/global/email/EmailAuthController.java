package com.example.project.global.email;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.example.project.security.auth.SignupVerificationService;

import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;

@RestController
@RequestMapping("/api/auth")
@RequiredArgsConstructor
public class EmailAuthController {

    private final EmailAuthService emailAuthService;
    private final EmailSendLimiter sendLimiter;
    private final SignupVerificationService signupVerification;

    @PostMapping("/email-request")
    public ResponseEntity<Boolean> requestEmail(@RequestParam("email") String email, HttpServletRequest request) {
        String target = EmailAddress.require(email);
        emailAuthService.requireReissuable(target);
        sendLimiter.count(target, VisitorAddress.of(request));
        emailAuthService.sendAuthCode(target);
        return ResponseEntity.ok(true);
    }

    @PostMapping("/email-verify")
    public ResponseEntity<EmailVerification> verifyEmail(
            @RequestParam("email") String email, // ("email") 추가
            @RequestParam("code") String code    // ("code") 추가
    ) {
        String target = EmailAddress.require(email);
        boolean verified = emailAuthService.verifyCode(target, code);
        return ResponseEntity.ok(new EmailVerification(verified, verified ? signupVerification.issue(target) : null));
    }
}
