package com.example.project.security.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

import com.example.project.global.neighborhood.Neighborhood;
import com.example.project.global.neighborhood.NeighborhoodRepository;
import com.example.project.member.domain.Users;
import com.example.project.member.repository.UsersRepository;
import com.example.project.security.auth.GoogleIdentityVerifier.GoogleIdentity;
import com.example.project.security.config.JwtService;
import com.example.project.security.token.TokenRepository;

/** 구글 계정은 구글이 확인한 토큰으로만 만들고 들어갈 수 있는지 확인한다. */
@ExtendWith(MockitoExtension.class)
class GoogleAccountLoginTest {

    private static final String MARKER = "google_oauth_user_no_password";
    private static final String EMAIL = "owner@example.com";

    @Mock private GoogleIdentityVerifier identityVerifier;
    @Mock private GoogleAuthService unusedGoogleAuthService;
    @Mock private UsersRepository usersRepository;
    @Mock private TokenRepository tokenRepository;
    @Mock private JwtService jwtService;
    @Mock private AuthenticationManager authenticationManager;
    @Mock private NeighborhoodRepository neighborhoodRepository;
    @Spy private PasswordEncoder passwordEncoder = new BCryptPasswordEncoder(4);

    @InjectMocks private AuthenticationService emailLogin;
    @InjectMocks private GoogleAuthController googleController;

    private GoogleAuthService googleLogin;

    @BeforeEach
    void setUp() {
        googleLogin = new GoogleAuthService(identityVerifier, usersRepository, tokenRepository, jwtService, passwordEncoder);
        lenient().when(jwtService.generateToken(any())).thenReturn("access");
        lenient().when(jwtService.generateRefreshToken(any())).thenReturn("refresh");
        lenient().when(tokenRepository.findAllValidTokenByUser(any())).thenReturn(List.of());
        lenient().when(neighborhoodRepository.findById(any())).thenReturn(Optional.of(new Neighborhood(11110L, "서울특별시", "종로구")));
    }

    @Test
    @DisplayName("코드에 적힌 구글 계정 구분값으로는 이메일 로그인을 할 수 없다")
    void emailLoginRejectsMarker() {
        AuthenticationRequest request = new AuthenticationRequest();
        request.setEmail(EMAIL);
        request.setPassword(MARKER);

        assertThatThrownBy(() -> emailLogin.authenticate(request)).isInstanceOf(BadCredentialsException.class);

        verifyNoInteractions(authenticationManager);
        verify(tokenRepository, never()).save(any());
    }

    @Test
    @DisplayName("구글 토큰이 틀리면 가입이 끝나지 않는다")
    void registerRejectsInvalidToken() throws Exception {
        when(identityVerifier.verify(null)).thenThrow(new IllegalArgumentException("Invalid Google ID Token"));

        ResponseEntity<GoogleAuthenticationResponse> response =
                googleController.completeGoogleRegistration(registerRequest(null, EMAIL));

        assertThat(response.getStatusCode().value()).isEqualTo(400);
        verify(usersRepository, never()).save(any());
    }

    @Test
    @DisplayName("본문에 다른 이메일을 넣어도 구글이 확인한 이메일로 가입한다")
    void registerUsesVerifiedEmail() throws Exception {
        when(identityVerifier.verify("id-token")).thenReturn(new GoogleIdentity(EMAIL, "주인"));
        when(usersRepository.findByEmail(EMAIL)).thenReturn(Optional.empty());
        when(usersRepository.save(any())).thenAnswer(call -> {
            Users saved = call.getArgument(0);
            saved.setUserId(7L);
            return saved;
        });

        ResponseEntity<GoogleAuthenticationResponse> response =
                googleController.completeGoogleRegistration(registerRequest("id-token", "victim@example.com"));

        ArgumentCaptor<Users> saved = ArgumentCaptor.forClass(Users.class);
        verify(usersRepository).save(saved.capture());
        assertThat(saved.getValue().getEmail()).isEqualTo(EMAIL);
        assertThat(response.getBody().getUserId()).isEqualTo(7L);
        assertThat(response.getBody().getToken()).isEqualTo("access");
    }

    @Test
    @DisplayName("구글로 가입한 계정은 구글 로그인이 되고 사용자 번호를 받는다")
    void googleLoginWorksForGoogleAccount() throws Exception {
        Users account = user(MARKER);
        when(identityVerifier.verify("id-token")).thenReturn(new GoogleIdentity(EMAIL, "주인"));
        when(usersRepository.findByEmail(EMAIL)).thenReturn(Optional.of(account));

        GoogleAuthenticationResponse response = googleLogin.authenticateGoogleUser("id-token");

        assertThat(response.getToken()).isEqualTo("access");
        assertThat(response.getUserId()).isEqualTo(7L);
    }

    @Test
    @DisplayName("이메일로 가입한 계정에는 구글 로그인으로 들어갈 수 없다")
    void googleLoginRejectsEmailAccount() throws Exception {
        Users account = user("my-password");
        when(identityVerifier.verify("id-token")).thenReturn(new GoogleIdentity(EMAIL, "주인"));
        when(usersRepository.findByEmail(EMAIL)).thenReturn(Optional.of(account));

        assertThatThrownBy(() -> googleLogin.authenticateGoogleUser("id-token"))
                .isInstanceOf(IllegalArgumentException.class);

        verify(tokenRepository, never()).save(any());
    }

    private Users user(String rawPassword) {
        return Users.builder().userId(7L).email(EMAIL).password(passwordEncoder.encode(rawPassword)).build();
    }

    private static GoogleRegisterRequest registerRequest(String idToken, String email) {
        return GoogleRegisterRequest.builder().idToken(idToken).email(email).nickname("별명").gender("F").age(30)
                .neighborhoodId(11110L).build();
    }
}
