package com.example.project.global.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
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

import com.example.project.domain.chat.repository.ChatRoomMemberRepository;
import com.example.project.member.domain.Users;
import com.example.project.security.config.JwtService;

/** STOMP CONNECT 프레임의 JWT 로 세션 사용자를 정하는지 확인한다. */
class WebSocketConfigTest {

    private final JwtService jwtService = mock(JwtService.class);
    private final UserDetailsService userDetailsService = mock(UserDetailsService.class);
    private final ChatRoomMemberRepository memberRepository = mock(ChatRoomMemberRepository.class);

    private ChannelInterceptor interceptor() {
        WebSocketConfig config = new WebSocketConfig(jwtService, userDetailsService, memberRepository,
                new AllowedOrigins(List.of("http://localhost:*")));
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

    // ---------- SUBSCRIBE: 방 멤버만 구독 ----------

    private Message<?> subscribe(String destination, Users user) {
        StompHeaderAccessor accessor = StompHeaderAccessor.create(StompCommand.SUBSCRIBE);
        accessor.setDestination(destination);
        accessor.setSubscriptionId("sub-0");
        if (user != null) {
            accessor.setUser(new UsernamePasswordAuthenticationToken(user, null, user.getAuthorities()));
        }
        accessor.setLeaveMutable(true);
        return MessageBuilder.createMessage(new byte[0], accessor.getMessageHeaders());
    }

    @Test
    void 방_멤버는_구독할_수_있다() {
        Users me = Users.builder().userId(7L).build();
        when(memberRepository.existsByRoomRoomIdAndUserUserId(1L, 7L)).thenReturn(true);

        Message<?> out = interceptor().preSend(subscribe("/sub/chat/room/1", me), mock(MessageChannel.class));

        assertThat(out).isNotNull();
    }

    @Test
    void 방_멤버가_아니면_구독을_거부한다() {
        Users other = Users.builder().userId(8L).build();
        when(memberRepository.existsByRoomRoomIdAndUserUserId(1L, 8L)).thenReturn(false);

        assertThatThrownBy(() -> interceptor().preSend(subscribe("/sub/chat/room/1", other), mock(MessageChannel.class)))
                .isInstanceOf(org.springframework.messaging.MessagingException.class);
    }

    @Test
    void 비로그인_구독은_거부하고_DB를_조회하지_않는다() {
        assertThatThrownBy(() -> interceptor().preSend(subscribe("/sub/chat/room/1", null), mock(MessageChannel.class)))
                .isInstanceOf(org.springframework.messaging.MessagingException.class);
        verify(memberRepository, never()).existsByRoomRoomIdAndUserUserId(anyLong(), anyLong());
    }

    @Test
    void 채팅방이_아닌_구독_경로와_잘못된_방번호는_거부한다() {
        Users me = Users.builder().userId(7L).build();
        for (String dest : List.of("/sub/other", "/sub/chat/room/abc", "/sub/chat/room/1/extra")) {
            assertThatThrownBy(() -> interceptor().preSend(subscribe(dest, me), mock(MessageChannel.class)))
                    .as(dest)
                    .isInstanceOf(org.springframework.messaging.MessagingException.class);
        }
    }

    // ---------- SEND: 컨트롤러 경로(/pub)로만 전송 ----------

    private Message<?> send(String destination) {
        StompHeaderAccessor accessor = StompHeaderAccessor.create(StompCommand.SEND);
        if (destination != null) {
            accessor.setDestination(destination);
        }
        accessor.setLeaveMutable(true);
        return MessageBuilder.createMessage(new byte[0], accessor.getMessageHeaders());
    }

    @Test
    void 구독_경로로_직접_보낸_메시지는_거부한다() {
        for (String dest : new String[]{"/sub/chat/room/1", "/pubx", null}) {
            assertThatThrownBy(() -> interceptor().preSend(send(dest), mock(MessageChannel.class)))
                    .as("%s", dest)
                    .isInstanceOf(org.springframework.messaging.MessagingException.class);
        }
    }

    @Test
    void 컨트롤러_경로로_보낸_메시지는_통과한다() {
        assertThat(interceptor().preSend(send("/pub/chat/message"), mock(MessageChannel.class))).isNotNull();
    }
}
