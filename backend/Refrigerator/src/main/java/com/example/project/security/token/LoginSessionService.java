package com.example.project.security.token;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.example.project.member.domain.Users;
import com.example.project.security.config.JwtService;

import lombok.RequiredArgsConstructor;

/** 로그인 토큰의 발급, 재발급, 폐기를 맡는다. 돌려준 토큰을 바로 쓸 수 있도록 open 과 renew 는 다른 트랜잭션 안에서 부르지 않는다. */
@Service
@RequiredArgsConstructor
public class LoginSessionService {

    public record IssuedTokens(String accessToken, String refreshToken) {
    }

    private final JwtService jwtService;
    private final TokenRepository tokenRepository;
    private final LoginSessionRepository sessionRepository;

    /** 새 로그인을 시작한다. 다른 기기의 접근 토큰은 폐기하지만, 그 기기는 자기 재발급 토큰으로 다시 이어 갈 수 있다. */
    @Transactional
    public IssuedTokens open(Users user) {
        String sessionId = UUID.randomUUID().toString();
        String refreshToken = jwtService.generateRefreshToken(user, sessionId);
        LocalDateTime expiresAt = LocalDateTime.ofInstant(
                jwtService.extractExpiration(refreshToken).toInstant(), ZoneId.systemDefault());
        sessionRepository.deleteExpiredOfUser(user.getUserId(), LocalDateTime.now());
        sessionRepository.save(new LoginSession(sessionId, user.getUserId(), expiresAt));
        return new IssuedTokens(replaceAccessToken(user, sessionId), refreshToken);
    }

    /**
     * 새 접근 토큰을 발급한다. 서명과 만료는 부르는 쪽이 확인한다.
     * 로그아웃했거나 재발급 토큰이 아니면 빈 값이다. 접근 토큰에는 로그인 번호와 다른 jti 가 들어 있어 여기서 걸러진다.
     */
    @Transactional
    public Optional<String> renew(Users user, String refreshToken) {
        String sessionId = jwtService.extractId(refreshToken);
        if (sessionId == null) {
            return Optional.empty();
        }
        return sessionRepository.findForUpdate(sessionId)
                .filter(session -> session.getUserId().equals(user.getUserId()))
                .map(session -> replaceAccessToken(user, sessionId));
    }

    /** 접근 토큰이 속한 로그인을 끝낸다. 로그인 번호가 없는 예전 토큰이면 그 토큰만 폐기한다. */
    @Transactional
    public void close(Token accessToken) {
        if (accessToken.getSessionId() != null) {
            sessionRepository.deleteSession(accessToken.getSessionId());
            revoke(tokenRepository.findAllBySessionId(accessToken.getSessionId()));
        }
        revoke(List.of(accessToken));
    }

    /**
     * 접근 토큰이 속한 로그인만 남기고 다른 기기의 로그인을 끝낸다. 로그인 번호가 없는 예전 토큰이면 그 토큰만 남긴다.
     * 지금 기기를 알 수 없으면 아무것도 끝내지 않고 예외를 던진다.
     */
    @Transactional
    public void closeOthers(Users user, String accessToken) {
        Token current = tokenRepository.findByToken(accessToken)
                .orElseThrow(() -> new IllegalStateException("로그인 정보를 확인할 수 없습니다. 다시 로그인해 주세요."));
        String sessionId = current.getSessionId();
        if (sessionId == null) {
            sessionRepository.deleteAllOfUser(user.getUserId());
        } else {
            sessionRepository.deleteOthersOfUser(user.getUserId(), sessionId);
        }
        // 같은 로그인에서 방금 재발급된 토큰도 남도록 토큰이 아니라 로그인 번호로 비교한다
        revoke(tokenRepository.findAllValidTokenByUser(user.getUserId()).stream()
                .filter(token -> sessionId == null
                        ? !token.getId().equals(current.getId())
                        : !sessionId.equals(token.getSessionId()))
                .toList());
    }

    private String replaceAccessToken(Users user, String sessionId) {
        revoke(tokenRepository.findAllValidTokenByUser(user.getUserId()));
        String accessToken = jwtService.generateToken(user);
        tokenRepository.save(Token.builder().user(user).token(accessToken).tokenType(TokenType.BEARER)
                .sessionId(sessionId).build());
        return accessToken;
    }

    private void revoke(List<Token> tokens) {
        tokens.forEach(token -> {
            token.setExpired(true);
            token.setRevoked(true);
        });
        tokenRepository.saveAll(tokens);
    }
}
