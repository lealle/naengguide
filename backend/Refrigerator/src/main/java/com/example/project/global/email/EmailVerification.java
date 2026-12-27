package com.example.project.global.email;

/**
 * 인증번호 확인 결과.
 *
 * @param signupToken 가입 요청에 함께 보내는 확인값. 인증번호가 틀리면 null
 */
public record EmailVerification(boolean verified, String signupToken) {
}
