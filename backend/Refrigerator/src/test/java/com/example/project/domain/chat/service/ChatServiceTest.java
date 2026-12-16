package com.example.project.domain.chat.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.access.AccessDeniedException;

import com.example.project.domain.chat.domain.ChatRoom;
import com.example.project.domain.chat.dto.ChatMessageRequest;
import com.example.project.domain.chat.dto.ChatMessageResponse;
import com.example.project.domain.chat.repository.ChatMessageRepository;
import com.example.project.domain.chat.repository.ChatRoomMemberRepository;
import com.example.project.domain.chat.repository.ChatRoomRepository;
import com.example.project.member.domain.Users;
import com.example.project.member.repository.UsersRepository;

@ExtendWith(MockitoExtension.class)
class ChatServiceTest {

    @Mock private ChatRoomRepository chatRoomRepository;
    @Mock private ChatRoomMemberRepository chatRoomMemberRepository;
    @Mock private ChatMessageRepository chatMessageRepository;
    @Mock private UsersRepository usersRepository;

    @InjectMocks private ChatService chatService;

    private ChatMessageRequest request(Long roomId, Long senderId) {
        ChatMessageRequest request = new ChatMessageRequest();
        request.setRoomId(roomId);
        request.setSenderId(senderId);
        request.setContent("안녕하세요");
        request.setType("TALK");
        return request;
    }

    @Test
    void 방_멤버가_아니면_메시지를_저장하지_않는다() {
        when(chatRoomRepository.findById(1L)).thenReturn(Optional.of(ChatRoom.builder().roomId(1L).build()));
        when(usersRepository.findByUserId(7L)).thenReturn(Optional.of(Users.builder().userId(7L).build()));
        when(chatRoomMemberRepository.existsByRoomRoomIdAndUserUserId(1L, 7L)).thenReturn(false);

        assertThatThrownBy(() -> chatService.saveMessage(request(1L, 7L)))
                .isInstanceOf(AccessDeniedException.class);
        verify(chatMessageRepository, never()).save(any());
    }

    @Test
    void 방_멤버면_메시지를_저장한다() {
        when(chatRoomRepository.findById(1L)).thenReturn(Optional.of(ChatRoom.builder().roomId(1L).build()));
        when(usersRepository.findByUserId(7L)).thenReturn(Optional.of(Users.builder().userId(7L).nickname("냉이").build()));
        when(chatRoomMemberRepository.existsByRoomRoomIdAndUserUserId(1L, 7L)).thenReturn(true);

        ChatMessageResponse response = chatService.saveMessage(request(1L, 7L));

        assertThat(response.getSenderId()).isEqualTo(7L);
        verify(chatMessageRepository).save(any());
    }

    @Test
    void 방_멤버가_아니면_대화_이력을_볼_수_없다() {
        when(chatRoomMemberRepository.existsByRoomRoomIdAndUserUserId(1L, 8L)).thenReturn(false);

        assertThatThrownBy(() -> chatService.getMessages(1L, 8L))
                .isInstanceOf(AccessDeniedException.class);
        verify(chatMessageRepository, never()).findByRoomRoomIdOrderByCreatedAtAsc(any());
    }

    @Test
    void 로그인하지_않으면_대화_이력을_볼_수_없다() {
        assertThatThrownBy(() -> chatService.getMessages(1L, null))
                .isInstanceOf(AccessDeniedException.class);
        verify(chatMessageRepository, never()).findByRoomRoomIdOrderByCreatedAtAsc(any());
    }

    @Test
    void 방_멤버면_대화_이력을_본다() {
        when(chatRoomMemberRepository.existsByRoomRoomIdAndUserUserId(1L, 7L)).thenReturn(true);
        when(chatMessageRepository.findByRoomRoomIdOrderByCreatedAtAsc(1L)).thenReturn(List.of());

        assertThat(chatService.getMessages(1L, 7L)).isEmpty();
    }
}
