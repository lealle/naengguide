package com.example.project.global.email;

import java.util.Locale;
import java.util.regex.Pattern;

import com.example.project.global.exception.CustomException;

/** 인증번호를 받을 이메일. 보내기, 확인, 가입, 탈퇴가 같은 값을 쓰도록 한 가지 모양으로 바꾼다. */
public final class EmailAddress {

    private static final Pattern FORMAT = Pattern.compile("[^\\s@]+@[^\\s@]+\\.[^\\s@]+");
    private static final int MAX_LENGTH = 100;

    private EmailAddress() {
    }

    /** 앞뒤 공백을 뺀 소문자 주소 */
    public static String normalize(String input) {
        return input.trim().toLowerCase(Locale.ROOT);
    }

    public static String require(String input) {
        String email = input == null ? "" : normalize(input);
        if (email.length() > MAX_LENGTH || !FORMAT.matcher(email).matches()) {
            throw new CustomException("이메일 주소를 확인해 주세요.", "INVALID_EMAIL");
        }
        return email;
    }
}
