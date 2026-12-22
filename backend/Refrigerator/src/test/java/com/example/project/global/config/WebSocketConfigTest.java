package com.example.project.global.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.simp.config.ChannelRegistration;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.ChannelInterceptor;
import org.springframework.messaging.support.MessageBuilder;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.userdetails.UserDetailsService;

import com.example.project.member.domain.Users;
import com.example.project.security.config.JwtService;

/** STOMP CONNECT 프레임의 JWT 로 세션 사용자를 정하는지 확인한다. */
class WebSocketConfigTest {

    private final JwtService jwtService = mock(JwtService.class);
    private final UserDetailsService userDetailsService = mock(UserDetailsService.class);

    private ChannelInterceptor interceptor() {
        WebSocketConfig config = new WebSocketConfig(jwtService, userDetailsService);
        ExposedRegistration registration = new ExposedRegistration();
        config.configureClientInboundChannel(registration);
        return registration.interceptors().get(0);
    }

    /** ChannelRegistration.getInterceptors() 가 protected 라 테스트용으로 노출한다. */
    private static class ExposedRegistration extends ChannelRegistration {
        List<ChannelInterceptor> interceptors() {
            return getInterceptors();
        }
    }

    private Message<?> connect(String authorization) {
        StompHeaderAccessor accessor = StompHeaderAccessor.create(StompCommand.CONNECT);
        if (authorization != null) {
            accessor.addNativeHeader("Authorization", authorization);
        }
        accessor.setLeaveMutable(true);
        return MessageBuilder.createMessage(new byte[0], accessor.getMessageHeaders());
    }

    @Test
    void 유효한_토큰이면_세션_사용자를_붙인다() {
        Users me = Users.builder().userId(7L).email("me@test").build();
        when(jwtService.extractUsername("good")).thenReturn("me@test");
        when(userDetailsService.loadUserByUsername("me@test")).thenReturn(me);
        when(jwtService.isTokenValid("good", me)).thenReturn(true);

        Message<?> out = interceptor().preSend(connect("Bearer good"), mock(MessageChannel.class));

        var user = StompHeaderAccessor.wrap(out).getUser();
        assertThat(user).isInstanceOf(UsernamePasswordAuthenticationToken.class);
        assertThat(((UsernamePasswordAuthenticationToken) user).getPrincipal()).isSameAs(me);
    }

    @Test
    void 토큰이_없거나_무효면_사용자를_붙이지_않는다() {
        Users me = Users.builder().userId(7L).email("me@test").build();
        when(jwtService.extractUsername("bad")).thenReturn("me@test");
        when(userDetailsService.loadUserByUsername("me@test")).thenReturn(me);
        when(jwtService.isTokenValid("bad", me)).thenReturn(false);

        for (String header : List.of("Bearer bad", "Basic xyz")) {
            Message<?> out = interceptor().preSend(connect(header), mock(MessageChannel.class));
            assertThat(StompHeaderAccessor.wrap(out).getUser()).isNull();
        }
        Message<?> out = interceptor().preSend(connect(null), mock(MessageChannel.class));
        assertThat(StompHeaderAccessor.wrap(out).getUser()).isNull();
    }
}
