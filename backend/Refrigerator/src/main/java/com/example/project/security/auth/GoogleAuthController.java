package com.example.project.security.auth;

import com.example.project.global.neighborhood.Neighborhood;
import com.example.project.global.neighborhood.NeighborhoodRepository;
import com.example.project.member.domain.Users;
import com.example.project.member.repository.UsersRepository;
import com.example.project.security.auth.GoogleIdentityVerifier.GoogleIdentity;
import com.example.project.security.config.JwtService;
import com.example.project.security.token.Token;
import com.example.project.security.token.TokenRepository;
import com.example.project.security.token.TokenType;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.security.GeneralSecurityException;
import java.util.Optional;

@RestController
@RequestMapping("/api/auth/google")
@RequiredArgsConstructor
public class GoogleAuthController {

    private final GoogleAuthService googleAuthService;
    private final GoogleIdentityVerifier identityVerifier;
    private final UsersRepository usersRepository; // Inject UsersRepository
    private final TokenRepository tokenRepository;
    private final PasswordEncoder passwordEncoder; // Inject PasswordEncoder
    private final JwtService jwtService; // Inject JwtService
    private final NeighborhoodRepository neighborhoodRepository;

    @PostMapping("/signin")
    public ResponseEntity<GoogleAuthenticationResponse> googleSignIn(@RequestBody GoogleLoginRequest request) {
        try {
            GoogleAuthenticationResponse authResponse = googleAuthService.authenticateGoogleUser(request.getIdToken());
            return ResponseEntity.ok(authResponse);
        } catch (GeneralSecurityException | IOException | IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(GoogleAuthenticationResponse.builder().token(null).error(e.getMessage()).build());
        }
    }

    @PostMapping("/register-complete")
    public ResponseEntity<GoogleAuthenticationResponse> completeGoogleRegistration(@RequestBody GoogleRegisterRequest request) {
        try {
            // 본문의 이메일은 믿지 않는다. 구글이 확인한 이메일로만 가입시킨다.
            GoogleIdentity identity = identityVerifier.verify(request.getIdToken());
            String email = identity.email();

            // Check if email already exists to prevent duplicate registration in this final step
            if (usersRepository.findByEmail(email).isPresent()) {
                throw new IllegalArgumentException("Email already registered.");
            }
            Optional<Neighborhood> neighborhood1 = neighborhoodRepository.findById(request.getNeighborhoodId());
            Users user = Users.builder()
                    .email(email)
                    .nickname(request.getNickname() != null ? request.getNickname() : email)
                    .password(passwordEncoder.encode(GoogleAccountMarker.VALUE))
                    .gender(request.getGender())
                    .age(request.getAge())
                    .zipCode(request.getZipcode())
                    .addressBase(request.getAddressBase())
                    .addressDetail(request.getAddressDetail())
                    .monthlyFoodBudget(request.getMonthlyFoodBudget())
                    .neighborhood(neighborhood1.get())
                    .build();
            var savedUser = usersRepository.save(user);

            var jwtToken = jwtService.generateToken(user);
            var refreshToken = jwtService.generateRefreshToken(user);
            revokeAllUserTokens(user);
            saveUserToken(savedUser, jwtToken);

            return ResponseEntity.ok(
                    GoogleAuthenticationResponse.builder()
                            .token(jwtToken)
                            .refreshToken(refreshToken)
                            .newUser(false) // 회원가입 완료
                            .userId(savedUser.getUserId())
                            .build()
            );

        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(GoogleAuthenticationResponse.builder().token(null).error(e.getMessage()).build());
        } catch (Exception e) {
            return ResponseEntity.internalServerError().body(GoogleAuthenticationResponse.builder().token(null).error("Registration failed: " + e.getMessage()).build());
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
