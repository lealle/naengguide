package com.example.project.domain.chat.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;

import com.example.project.domain.chat.dto.ChatMessageRequest;
import com.example.project.domain.chat.dto.ChatMessageResponse;
import com.example.project.domain.chat.service.ChatService;
import com.example.project.member.domain.Users;

@ExtendWith(MockitoExtension.class)
class ChatMessageControllerTest {

    @Mock private SimpMessagingTemplate messagingTemplate;
    @Mock private ChatService chatService;

    @InjectMocks private ChatMessageController controller;

    private ChatMessageRequest request(Long senderId) {
        ChatMessageRequest request = new ChatMessageRequest();
        request.setRoomId(1L);
        request.setSenderId(senderId);
        request.setContent("hi");
        return request;
    }

    @Test
    void 보낸사람은_payload가_아니라_인증된_사용자로_정한다() {
        Users me = Users.builder().userId(7L).build();
        var principal = new UsernamePasswordAuthenticationToken(me, null, List.of());
        when(chatService.saveMessage(any())).thenReturn(ChatMessageResponse.builder().senderId(7L).build());

        controller.sendMessage(request(999L), principal); // 999 = 위조 시도

        ArgumentCaptor<ChatMessageRequest> captor = ArgumentCaptor.forClass(ChatMessageRequest.class);
        verify(chatService).saveMessage(captor.capture());
        assertThat(captor.getValue().getSenderId()).isEqualTo(7L);
    }

    @Test
    void 인증_없이_보낸_메시지는_거절한다() {
        assertThatThrownBy(() -> controller.sendMessage(request(7L), null))
                .isInstanceOf(AccessDeniedException.class);
        verify(chatService, never()).saveMessage(any());
    }

    @Test
    void 입장_알림도_인증된_사용자로_정하고_없으면_거절한다() {
        Users me = Users.builder().userId(7L).build();
        var principal = new UsernamePasswordAuthenticationToken(me, null, List.of());
        ChatMessageRequest enter = request(999L);

        controller.enterRoom(enter, principal);
        assertThat(enter.getSenderId()).isEqualTo(7L);

        assertThatThrownBy(() -> controller.enterRoom(request(7L), null))
                .isInstanceOf(AccessDeniedException.class);
    }
}
