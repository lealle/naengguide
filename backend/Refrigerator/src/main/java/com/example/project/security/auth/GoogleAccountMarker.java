package com.example.project.security.auth;

/**
 * 구글로 가입한 계정에는 비밀번호가 없어서, 비밀번호 칸에 이 값을 암호화해 넣어 구분한다.
 * 코드에 적힌 값이므로 비밀이 아니다. 이메일 로그인에서는 절대 받지 않는다.
 */
public final class GoogleAccountMarker {

    public static final String VALUE = "google_oauth_user_no_password";

    private GoogleAccountMarker() {
    }
}
