package com.example.project.security.auth;

import com.google.api.client.googleapis.auth.oauth2.GoogleIdToken;
import com.google.api.client.googleapis.auth.oauth2.GoogleIdTokenVerifier;
import com.google.api.client.http.javanet.NetHttpTransport;
import com.google.api.client.json.gson.GsonFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.security.GeneralSecurityException;
import java.util.Collections;

/** 구글 ID 토큰을 확인하고, 구글이 확인해 준 이메일과 이름만 돌려준다. */
@Component
public class GoogleIdentityVerifier {

    /** 구글이 확인한 사용자 정보. */
    public record GoogleIdentity(String email, String name) {
    }

    private final GoogleIdTokenVerifier verifier;

    public GoogleIdentityVerifier(@Value("${google.oauth.client-id}") String googleClientId) {
        this.verifier = new GoogleIdTokenVerifier.Builder(new NetHttpTransport(), GsonFactory.getDefaultInstance())
                .setAudience(Collections.singletonList(googleClientId))
                .build();
    }

    /** 토큰이 없거나 틀리거나 만료됐거나, 구글이 이메일을 확인하지 않은 계정이면 IllegalArgumentException. */
    public GoogleIdentity verify(String idToken) throws GeneralSecurityException, IOException {
        if (idToken == null || idToken.isBlank()) {
            throw new IllegalArgumentException("Invalid Google ID Token");
        }
        GoogleIdToken verified = verifier.verify(idToken);
        if (verified == null || !Boolean.TRUE.equals(verified.getPayload().getEmailVerified())) {
            throw new IllegalArgumentException("Invalid Google ID Token");
        }
        return new GoogleIdentity(verified.getPayload().getEmail(), (String) verified.getPayload().get("name"));
    }
}
