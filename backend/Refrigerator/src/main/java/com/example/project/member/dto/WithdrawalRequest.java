package com.example.project.member.dto;

/** 구글로 가입한 계정은 비밀번호가 없어 본문을 보내지 않아도 된다. */
public record WithdrawalRequest(String password) {
}
