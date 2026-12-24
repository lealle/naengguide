package com.example.project.security.auth;

import com.example.project.member.domain.Users;
import com.example.project.member.repository.UsersRepository;
import com.example.project.security.auth.GoogleIdentityVerifier.GoogleIdentity;
import com.example.project.security.config.JwtService;
import com.example.project.security.token.Token;
import com.example.project.security.token.TokenRepository;
import com.example.project.security.token.TokenType;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.security.GeneralSecurityException;
import java.util.Optional;

@Service
@RequiredArgsConstructor
@Slf4j
public class GoogleAuthService {

    private final GoogleIdentityVerifier identityVerifier;
    private final UsersRepository usersRepository;
    private final TokenRepository tokenRepository;
    private final JwtService jwtService;
    private final PasswordEncoder passwordEncoder;

    public GoogleAuthenticationResponse authenticateGoogleUser(String idToken) throws GeneralSecurityException, IOException {
        GoogleIdentity identity = identityVerifier.verify(idToken);
        String email = identity.email();
        String name = identity.name();

        Optional<Users> existingUser = usersRepository.findByEmail(email);

        if (existingUser.isEmpty()) {
            // User is new: DO NOT save user yet, just return newUser flag.
            // Frontend will then navigate to GoogleSignUpScreen to collect more info.
            return GoogleAuthenticationResponse.builder()
                    .token(null) // No JWT token yet for new users
                    .newUser(true) // Indicate it's a new user
                    .email(email) // Pass email for signup screen
                    .nickname(name) // Pass nickname for signup screen
                    .onboardingSurveyCompleted(false) // For new users, this is always false.
                    .build();
        } else {
            // User exists: Authenticate and generate JWT token.
            Users user = existingUser.get();

            // 구글로 가입한 계정만 구글 로그인을 허용한다. 이메일로 가입한 계정과 자동으로 연결하지 않는다.
            if (!passwordEncoder.matches(GoogleAccountMarker.VALUE, user.getPassword())) {
                throw new IllegalArgumentException("이메일로 가입한 계정입니다. 이메일과 비밀번호로 로그인해 주세요.");
            }

            var jwtToken = jwtService.generateToken(user);
            var refreshToken = jwtService.generateRefreshToken(user);
            revokeAllUserTokens(user);
            saveUserToken(user, jwtToken);

            return GoogleAuthenticationResponse.builder()
                    .token(jwtToken)
                    .refreshToken(refreshToken)
                    .newUser(false) // Indicate it's an existing user
                    .email(email) // Include email for consistency
                    .nickname(name) // Include nickname for consistency
                    .onboardingSurveyCompleted(user.getOnboardingSurveyCompleted())
                    .userId(user.getUserId())
                    .build();
        }
    }

    private void saveUserToken(Users user, String jwtToken) {
        var token = Token.builder()
                .user(user)
                .token(jwtToken)
                .tokenType(TokenType.BEARER)
                .expired(false)
                .revoked(false)
                .build();
        tokenRepository.save(token);
    }

    private void revokeAllUserTokens(Users user) {
        var validUserTokens =
                tokenRepository.findAllValidTokenByUser(user.getUserId());

        if (validUserTokens.isEmpty()) return;

        validUserTokens.forEach(token -> {
            token.setExpired(true);
            token.setRevoked(true);
        });

        tokenRepository.saveAll(validUserTokens);
    }
}