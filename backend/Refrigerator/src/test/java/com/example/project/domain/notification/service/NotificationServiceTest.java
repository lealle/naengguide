package com.example.project.domain.notification.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;

import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.access.AccessDeniedException;

import com.example.project.domain.notification.domain.Notification;
import com.example.project.domain.notification.repository.NotificationRepository;
import com.example.project.member.domain.Users;
import com.example.project.member.repository.UsersRepository;

@ExtendWith(MockitoExtension.class)
class NotificationServiceTest {

    @Mock private NotificationRepository notificationRepository;
    @Mock private UsersRepository usersRepository;

    @InjectMocks private NotificationService service;

    private final Users owner = Users.builder().userId(7L).build();

    private Notification notification() {
        return Notification.builder().notificationId(1L).user(owner).title("t").build();
    }

    @Test
    void 남의_알림은_읽음_처리할_수_없다() {
        Notification n = notification();
        when(notificationRepository.findById(1L)).thenReturn(Optional.of(n));

        assertThatThrownBy(() -> service.markAsRead(1L, 8L)).isInstanceOf(AccessDeniedException.class);
        assertThat(n.getReadAt()).isNull();
    }

    @Test
    void 로그인하지_않으면_읽음_처리할_수_없다() {
        assertThatThrownBy(() -> service.markAsRead(1L, null)).isInstanceOf(AccessDeniedException.class);
    }

    @Test
    void 본인_알림은_읽음_처리한다() {
        Notification n = notification();
        when(notificationRepository.findById(1L)).thenReturn(Optional.of(n));

        service.markAsRead(1L, 7L);

        assertThat(n.getReadAt()).isNotNull();
    }
}
