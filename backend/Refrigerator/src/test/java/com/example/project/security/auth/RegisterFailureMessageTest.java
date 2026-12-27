package com.example.project.security.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.crypto.password.PasswordEncoder;

import com.example.project.global.neighborhood.Neighborhood;
import com.example.project.global.neighborhood.NeighborhoodRepository;
import com.example.project.member.domain.Users;
import com.example.project.member.repository.UsersRepository;
import com.example.project.security.config.JwtService;
import com.example.project.security.token.TokenRepository;

/** 가입이 실패했을 때 실제 이유를 알려 주는지 확인한다. */
@ExtendWith(MockitoExtension.class)
class RegisterFailureMessageTest {

    private static final String EMAIL = "new@example.com";

    @Mock private UsersRepository usersRepository;
    @Mock private TokenRepository tokenRepository;
    @Mock private JwtService jwtService;
    @Mock private AuthenticationManager authenticationManager;
    @Mock private PasswordEncoder passwordEncoder;
    @Mock private NeighborhoodRepository neighborhoodRepository;
    @Mock private SignupVerificationService signupVerification;

    @InjectMocks private AuthenticationService service;

    private AuthenticationController controller;

    @BeforeEach
    void setUp() {
        controller = new AuthenticationController(service);
        lenient().when(signupVerification.useTicket(any(), any(), any()))
                .thenAnswer(call -> call.<Supplier<?>>getArgument(2).get());
        lenient().when(usersRepository.save(any())).thenAnswer(call -> call.getArgument(0));
        lenient().when(tokenRepository.findAllValidTokenByUser(any())).thenReturn(List.of());
        lenient().when(neighborhoodRepository.findById(11110L))
                .thenReturn(Optional.of(new Neighborhood(11110L, "서울특별시", "종로구")));
    }

    @Test
    @DisplayName("이미 가입된 이메일이면 409로 알린다")
    void tellsDuplicateEmail() {
        when(usersRepository.findByEmail(EMAIL)).thenReturn(Optional.of(Users.builder().email(EMAIL).build()));

        ResponseEntity<AuthenticationResponse> response = controller.register(request());

        assertThat(response.getStatusCode().value()).isEqualTo(409);
        assertThat(response.getBody().getError()).contains("이미 가입된 이메일");
        verify(usersRepository, never()).save(any());
    }

    @Test
    @DisplayName("다른 이유로 저장하지 못하면 이메일 중복이라고 하지 않는다")
    void doesNotBlameEmailForOtherFailures() {
        when(usersRepository.save(any())).thenThrow(new DataIntegrityViolationException("NICKNAME too long"));

        ResponseEntity<AuthenticationResponse> response = controller.register(request());

        assertThat(response.getStatusCode().value()).isEqualTo(400);
        assertThat(response.getBody().getError()).contains("회원가입에 실패").doesNotContain("이미 가입된");
    }

    @Test
    @DisplayName("동네가 없거나 목록에 없으면 동네를 골라 달라고 한다")
    void asksForNeighborhood() {
        for (Long neighborhoodId : new Long[] { null, 99999L }) {
            RegisterRequest request = request();
            request.setNeighborhoodId(neighborhoodId);

            ResponseEntity<AuthenticationResponse> response = controller.register(request);

            assertThat(response.getStatusCode().value()).isEqualTo(400);
            assertThat(response.getBody().getError()).contains("동네");
        }
        verify(usersRepository, never()).save(any());
    }

    private static RegisterRequest request() {
        return RegisterRequest.builder().email(EMAIL).nickname("new").password("pw").neighborhoodId(11110L).build();
    }
}
