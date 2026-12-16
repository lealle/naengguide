package com.example.project.global.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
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

    @Override
    public void registerStompEndpoints(StompEndpointRegistry registry) {
        // Flutter에서 연결할 엔드포인트: ws://서버주소:8080/ws-stomp
        registry.addEndpoint("/ws-stomp")
                .setAllowedOriginPatterns("*"); // 테스트를 위해 모든 오리진 허용
        // 보안상 특정 도메인만 허용해야 하지만, 개발 중에는 Flutter 앱이나 웹에서 자유롭게 접근할 수 있도록 모든 경로를 허용하는 설정입니다.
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

                // 채팅 본문(payload)은 개인정보라 로그에 남기지 않습니다.
                if (accessor != null && log.isDebugEnabled()) {
                    log.debug("STOMP {} {}", accessor.getCommand(), accessor.getDestination());
                }
                return message;
            }
        });
    }
}