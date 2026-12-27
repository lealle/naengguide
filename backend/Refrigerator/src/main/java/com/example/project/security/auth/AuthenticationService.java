package com.example.project.security.auth;

import com.example.project.global.email.EmailAddress;
import com.example.project.global.neighborhood.Neighborhood;
import com.example.project.global.neighborhood.NeighborhoodRepository;
import com.example.project.member.domain.Users;
import com.example.project.member.repository.UsersRepository;
import com.example.project.security.config.JwtService;
import com.example.project.security.token.Token;
import com.example.project.security.token.TokenRepository;
import com.example.project.security.token.TokenType;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.jsonwebtoken.JwtException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestTemplate;

import java.io.IOException;
import java.sql.SQLException;
import java.util.Map;
import java.util.Optional;

@Service
@RequiredArgsConstructor
public class AuthenticationService {

	private final UsersRepository repository;
	private final TokenRepository tokenRepository;
	private final PasswordEncoder passwordEncoder;
	private final JwtService jwtService;
	private final AuthenticationManager authenticationManager;
	private final RestTemplate restTemplate; // RestTemplate을 빈으로 주입받아 사용
	private final NeighborhoodRepository neighborhoodRepository;
	private final SignupVerificationService signupVerification;

	/**
	 * 회원가입 처리. 이메일을 인증하고 받은 확인값이 있어야 한다.
	 */
	public AuthenticationResponse register(RegisterRequest request) {
		String email = EmailAddress.require(request.getEmail());
		return signupVerification.useTicket(email, request.getEmailToken(), () -> createMember(request, email));
	}

	private AuthenticationResponse createMember(RegisterRequest request, String email) {

		if (findMember(request.getEmail()).isPresent()) {
			throw new DuplicateEmailException("이미 가입된 이메일 주소입니다. 로그인을 시도해 주세요.");
		}

		Neighborhood neighborhood = Optional.ofNullable(request.getNeighborhoodId())
				.flatMap(neighborhoodRepository::findById)
				.orElseThrow(() -> new IllegalArgumentException("동네를 찾지 못했습니다. 주소를 다시 선택해 주세요."));

		// 회원 엔티티 생성
		var user = Users.builder().nickname(request.getNickname()).email(email)
				.password(passwordEncoder.encode(request.getPassword()))
				.gender(request.getGender())
				.age(request.getAge()).zipCode(request.getZipcode()).addressBase(request.getAddressBase())
				.addressDetail(request.getAddressDetail()).monthlyFoodBudget(request.getMonthlyFoodBudget())
				.neighborhood(neighborhood).build();

		try {
			// 사용자 저장 (여기서 유니크 제약조건 위반 시 예외 발생 가능)
			var savedUser = repository.save(user);
			repository.flush(); // 확인값과 함께 커밋되므로, 겹치는 이메일은 여기서 알아내 이유를 알린다

			// JWT 토큰 및 리프레시 토큰 생성
			var jwtToken = jwtService.generateToken(user);
			var refreshToken = jwtService.generateRefreshToken(user);

			// 사용자 토큰 저장
			saveUserToken(savedUser, jwtToken);

			return AuthenticationResponse.builder()
					.accessToken(jwtToken)
					.refreshToken(refreshToken)
					.userId(user.getUserId()) // DB에 저장된 user의 ID 반환
					.onboardingSurveyCompleted(false)
					.build();

		} catch (DataIntegrityViolationException e) {

			// DB 예외의 실제 원인이 SQL 예외인지 확인 (Oracle ORA-00001 등)
			Throwable rootCause = e.getRootCause();

			if (rootCause instanceof SQLException) {
				SQLException sqlEx = (SQLException) rootCause;

				// Oracle의 UNIQUE 제약조건 위반 에러 코드는 1
				if (sqlEx.getErrorCode() == 1) {
					throw e;
				}
				// 에러 메시지에 EMAIL 관련 제약조건이 포함된 경우
				// (예: SPRINGBOOT.SYS_C008889 → 이메일 유니크 제약)
				if (sqlEx.getMessage() != null && sqlEx.getMessage().contains("EMAIL")) {
					throw new DuplicateEmailException("이미 가입된 이메일 주소입니다.");
				}
			}

			// 이메일 중복이 아닌 다른 무결성 오류라면 그대로 예외 재발생
			throw e;
		}
	}

	/** 예전에는 이메일을 적은 그대로 저장했다. 적은 주소로 먼저 찾고, 없으면 지금 저장하는 모양으로 찾는다. */
	private Optional<Users> findMember(String typedEmail) {
		if (typedEmail == null) return Optional.empty();
		return repository.findByEmail(typedEmail)
				.or(() -> repository.findByEmail(EmailAddress.normalize(typedEmail)));
	}

	/**
	 * 일반 로그인 처리 (이메일 + 비밀번호)
	 */
	public AuthenticationResponse authenticate(AuthenticationRequest request) {

		// 구글로 가입한 계정의 구분값은 비밀번호로 쓸 수 없다
		if (GoogleAccountMarker.VALUE.equals(request.getPassword())) {
			throw new BadCredentialsException("password is not allowed");
		}

		// Spring Security 인증 처리
		String email = findMember(request.getEmail()).map(Users::getEmail).orElse(request.getEmail());
		authenticationManager.authenticate(new UsernamePasswordAuthenticationToken(email, request.getPassword()));

		// 인증 성공 시 사용자 조회
		var user = repository.findByEmail(email).orElseThrow();

		// JWT 및 Refresh Token 생성
		var jwtToken = jwtService.generateToken(user);
		var refreshToken = jwtService.generateRefreshToken(user);

		// 기존 토큰 모두 폐기
		revokeAllUserTokens(user);

		// 새 토큰 저장
		saveUserToken(user, jwtToken);

		return AuthenticationResponse.builder()
				.accessToken(jwtToken)
				.refreshToken(refreshToken)
				.userId(user.getUserId()) // 로그인 성공한 사용자 ID 반환
				.onboardingSurveyCompleted(user.getOnboardingSurveyCompleted())
				.build();
	}

	/**
	 * 사용자 토큰 저장
	 */
	private void saveUserToken(Users user, String jwtToken) {
		var token = Token.builder().user(user).token(jwtToken).tokenType(TokenType.BEARER).expired(false).revoked(false)
				.build();
		tokenRepository.save(token);
	}

	/**
	 * 해당 사용자의 모든 기존 토큰을 만료 처리
	 */
	private void revokeAllUserTokens(Users user) {
		var validUserTokens = tokenRepository.findAllValidTokenByUser(user.getUserId());

		if (validUserTokens.isEmpty())
			return;

		validUserTokens.forEach(token -> {
			token.setExpired(true);
			token.setRevoked(true);
		});

		tokenRepository.saveAll(validUserTokens);
	}

	/**
	 * Refresh Token을 이용해 Access Token 재발급.
	 * 토큰이 없거나 틀리거나 만료됐으면 모두 401 이다. 앱은 401 일 때만 로그인 정보를 지운다.
	 */
	public void refreshToken(HttpServletRequest request, HttpServletResponse response) throws IOException {
		final String refreshToken = bearerToken(request);
		final Users user = userOfValidToken(refreshToken);

		var accessToken = jwtService.generateToken(user);

		// 기존 토큰 폐기 후 새 토큰 저장
		revokeAllUserTokens(user);
		saveUserToken(user, accessToken);

		var authResponse = AuthenticationResponse.builder().accessToken(accessToken).refreshToken(refreshToken)
				.userId(user.getUserId()).build();

		response.setContentType(MediaType.APPLICATION_JSON_VALUE);
		new ObjectMapper().writeValue(response.getOutputStream(), authResponse);
	}

	private String bearerToken(HttpServletRequest request) {
		final String authHeader = request.getHeader(HttpHeaders.AUTHORIZATION);
		if (authHeader == null || !authHeader.startsWith("Bearer ") || authHeader.substring(7).isBlank()) {
			throw new BadCredentialsException("refresh token is missing");
		}
		return authHeader.substring(7);
	}

	private Users userOfValidToken(String refreshToken) {
		try {
			return Optional.ofNullable(jwtService.extractUsername(refreshToken))
					.flatMap(repository::findByEmail)
					.filter(user -> jwtService.isTokenValid(refreshToken, user))
					.orElseThrow(() -> new BadCredentialsException("refresh token is not valid"));
		} catch (JwtException e) {
			throw new BadCredentialsException("refresh token is not valid", e);
		}
	}


	public AuthenticationResponse quickRegister(AuthenticationRequest request) {
	    // 1. 관리자 생성용 기본 동네 설정 (예: ID가 1인 동네를 기본값으로 설정하거나 DB에서 하나 가져옴)
	    // 만약 Neighborhood가 필수라면 아래처럼 기본값을 찾아 넣어줘야 합니다.
		Neighborhood defaultNeighborhood = neighborhoodRepository.findFirstBy()
	            .orElseThrow(() -> new RuntimeException("등록된 동네 정보가 최소 하나는 있어야 합니다."));
		
		
	    // 2. 회원 엔티티 생성 (필수 필드들은 임시값으로 채움)
	    var user = Users.builder()
	    		.email(request.getEmail())
	            .password(passwordEncoder.encode(request.getPassword()))
	            .nickname("관리자생성_" + System.currentTimeMillis()) // 중복 방지
	            .gender("F")            
	            .age(0)                   // 하드코딩: 0세
	            .zipCode("00000")         // 하드코딩: 기본 우편번호
	            .addressBase("서울시")     // 하드코딩: 기본 주소
	            .addressDetail("상세주소 없음") // 하드코딩
	            .neighborhood(defaultNeighborhood)
	            .onboardingSurveyCompleted(false)
	            .build();

	    
	    
	    try {
	        // 3. 사용자 저장
	        var savedUser = repository.save(user);

	        // 4. JWT 토큰 및 리프레시 토큰 생성 (로그인 세션 유지용)
	        var jwtToken = jwtService.generateToken(savedUser);
	        var refreshToken = jwtService.generateRefreshToken(savedUser);

	        // 5. 토큰 저장 (기존 saveUserToken 메서드 활용)
	        saveUserToken(savedUser, jwtToken);

	        return AuthenticationResponse.builder()
	                .accessToken(jwtToken)
	                .refreshToken(refreshToken)
	                .userId(savedUser.getUserId())
	                .onboardingSurveyCompleted(false)
	                .build();

	    } catch (DataIntegrityViolationException e) {
	        // 이메일 중복 체크 로직 (기존 register와 동일)
	        Throwable rootCause = e.getRootCause();
	        if (rootCause instanceof SQLException) {
	            SQLException sqlEx = (SQLException) rootCause;
	            if (sqlEx.getErrorCode() == 1 || (sqlEx.getMessage() != null && sqlEx.getMessage().contains("EMAIL"))) {
	                throw new DuplicateEmailException("이미 가입된 이메일 주소입니다.");
	            }
	        }
	        throw e;
	    }
	}
	

}
