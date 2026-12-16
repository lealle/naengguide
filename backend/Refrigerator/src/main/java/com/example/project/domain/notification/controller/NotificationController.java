package com.example.project.domain.notification.controller;


import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.example.project.domain.notification.service.NotificationService;
import com.example.project.member.domain.Users;

import lombok.RequiredArgsConstructor;

@RestController
@RequestMapping("/api/notifications")
@RequiredArgsConstructor
public class NotificationController {

    private final NotificationService notificationService;

    /**
     * 사용자의 전체 알림 목록을 조회합니다.
     */
    @GetMapping
    public ResponseEntity<?> getMyNotifications(@AuthenticationPrincipal Users user) {
        // 로그인 principal 은 Users 입니다(ApplicationConfig.userDetailsService). CustomUserDetails 로 받으면 항상 null.
        return ResponseEntity.ok(notificationService.getNotifications(requireUserId(user)));
    }

    /**
     * 특정 알림을 읽음 처리합니다.
     */
    @PatchMapping("/{notificationId}/read")
    public ResponseEntity<Void> markAsRead(@PathVariable Long notificationId,
            @AuthenticationPrincipal Users user) {
        notificationService.markAsRead(notificationId, requireUserId(user));
        return ResponseEntity.ok().build();
    }

    private Long requireUserId(Users user) {
        if (user == null) {
            throw new AccessDeniedException("로그인이 필요합니다.");
        }
        return user.getUserId();
    }
}
