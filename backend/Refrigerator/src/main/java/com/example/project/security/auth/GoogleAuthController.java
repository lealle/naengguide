package com.example.project.security.auth;

import com.example.project.global.neighborhood.Neighborhood;
import com.example.project.global.neighborhood.NeighborhoodRepository;
import com.example.project.member.domain.Users;
import com.example.project.member.repository.UsersRepository;
import com.example.project.security.auth.GoogleIdentityVerifier.GoogleIdentity;
import com.example.project.security.token.LoginSessionService;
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
    private final LoginSessionService loginSessionService;
    private final PasswordEncoder passwordEncoder; // Inject PasswordEncoder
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

            var tokens = loginSessionService.open(savedUser);

            return ResponseEntity.ok(
                    GoogleAuthenticationResponse.builder()
                            .token(tokens.accessToken())
                            .refreshToken(tokens.refreshToken())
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
}
