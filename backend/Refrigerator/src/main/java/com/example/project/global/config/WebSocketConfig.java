package com.example.project.global.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.MessageDeliveryException;
import org.springframework.messaging.simp.config.ChannelRegistration;
import org.springframework.messaging.simp.config.MessageBrokerRegistry;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.ChannelInterceptor;
import org.springframework.messaging.support.MessageHeaderAccessor;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.web.socket.config.annotation.EnableWebSocketMessageBroker;
import org.springframework.web.socket.config.annotation.StompEndpointRegistry;
import org.springframework.web.socket.config.annotation.WebSocketMessageBrokerConfigurer;
import org.springframework.web.socket.config.annotation.WebSocketTransportRegistration;

import java.security.Principal;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.example.project.domain.chat.repository.ChatRoomMemberRepository;
import com.example.project.member.domain.Users;
import com.example.project.security.config.JwtService;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

@Slf4j
@Configuration
@EnableWebSocketMessageBroker
@RequiredArgsConstructor
public class WebSocketConfig implements WebSocketMessageBrokerConfigurer {

    private final JwtService jwtService;
    private final UserDetailsService userDetailsService;
    private final ChatRoomMemberRepository chatRoomMemberRepository;
    private final AllowedOrigins allowedOrigins;

    /** 구독을 허용하는 유일한 경로: /sub/chat/room/{roomId} (숫자) */
    private static final Pattern CHAT_ROOM_TOPIC = Pattern.compile("^/sub/chat/room/([0-9]+)$");

    @Override
    public void registerStompEndpoints(StompEndpointRegistry registry) {
        // Flutter에서 연결할 엔드포인트: ws://서버주소:8080/ws-stomp
        // 허용 출처는 HTTP CORS 와 같은 app.cors.allowed-origins.
        // 네이티브 앱(Flutter 모바일)은 Origin 헤더를 보내지 않아 이 검사와 무관하다(Origin 이 없으면 통과).
        registry.addEndpoint("/ws-stomp")
                .setAllowedOriginPatterns(allowedOrigins.asArray());
    }

    @Override
    public void configureMessageBroker(MessageBrokerRegistry registry) {
        // 메시지를 받을 때(구독): /sub/chat/room/1
        registry.enableSimpleBroker("/sub");
        // 메시지를 보낼 때(발행): /pub/chat/message
        registry.setApplicationDestinationPrefixes("/pub");
    }
    
    @Override
    public void configureWebSocketTransport(WebSocketTransportRegistration registration) {
        registration.setMessageSizeLimit(128 * 1024); // 128KB로 확장
        registration.setSendBufferSizeLimit(512 * 1024); // 버퍼 크기 확장
        registration.setSendTimeLimit(20 * 1000); // 전송 시간 제한 20초
    }
    
    @Override
    public void configureClientInboundChannel(ChannelRegistration registration) {
        registration.interceptors(new ChannelInterceptor() {
            @Override
            public Message<?> preSend(Message<?> message, MessageChannel channel) {
                StompHeaderAccessor accessor = MessageHeaderAccessor.getAccessor(message, StompHeaderAccessor.class);

                // CONNECT 프레임의 Authorization 헤더로 사용자를 인증해 세션에 붙입니다.
                // 헤더가 없거나 무효면 익명으로 두고, 메시지 전송 단계(ChatMessageController)에서 거절합니다.
                if (accessor != null && StompCommand.CONNECT.equals(accessor.getCommand())) {
                    String authHeader = accessor.getFirstNativeHeader("Authorization");
                    if (authHeader != null && authHeader.startsWith("Bearer ")) {
                        String jwt = authHeader.substring(7);
                        try {
                            String email = jwtService.extractUsername(jwt);
                            UserDetails userDetails = userDetailsService.loadUserByUsername(email);
                            if (jwtService.isTokenValid(jwt, userDetails)) {
                                accessor.setUser(new UsernamePasswordAuthenticationToken(
                                        userDetails, null, userDetails.getAuthorities()));
                            }
                        } catch (Exception e) {
                            log.warn("STOMP CONNECT 토큰 검증 실패: {}", e.getMessage());
                        }
                    }
                }

                // SUBSCRIBE 는 방 멤버만. 다른 구독 경로는 모두 거부합니다(기본 거부).
                if (accessor != null && StompCommand.SUBSCRIBE.equals(accessor.getCommand())) {
                    authorizeSubscribe(accessor.getDestination(), accessor.getUser());
                }

                // 메시지 전송은 컨트롤러(/pub)로만 받습니다. /sub 로 직접 보내면 컨트롤러의 발신자·멤버 확인을 거치지 않고
                // 브로커가 구독자에게 바로 전달하므로 거부합니다.
                if (accessor != null && StompCommand.SEND.equals(accessor.getCommand())
                        && (accessor.getDestination() == null || !accessor.getDestination().startsWith("/pub/"))) {
                    throw new MessageDeliveryException("메시지를 보낼 수 없는 경로입니다.");
                }

                // 채팅 본문(payload)은 개인정보라 로그에 남기지 않습니다.
                if (accessor != null && log.isDebugEnabled()) {
                    log.debug("STOMP {} {}", accessor.getCommand(), accessor.getDestination());
                }
                return message;
            }
        });
    }

    private void authorizeSubscribe(String destination, Principal principal) {
        Matcher m = (destination == null) ? null : CHAT_ROOM_TOPIC.matcher(destination);
        if (m == null || !m.matches()) {
            throw new MessageDeliveryException("구독할 수 없는 경로입니다.");
        }
        if (!(principal instanceof UsernamePasswordAuthenticationToken token)
                || !(token.getPrincipal() instanceof Users user)) {
            throw new MessageDeliveryException("인증된 사용자만 구독할 수 있습니다.");
        }
        Long roomId = Long.valueOf(m.group(1));
        if (!chatRoomMemberRepository.existsByRoomRoomIdAndUserUserId(roomId, user.getUserId())) {
            throw new MessageDeliveryException("채팅방 참여자만 구독할 수 있습니다.");
        }
    }
}
