package com.example.project.domain.notification.controller;

import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.core.MethodParameter;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.support.WebDataBinderFactory;
import org.springframework.web.context.request.NativeWebRequest;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.method.support.ModelAndViewContainer;

import com.example.project.domain.notification.service.NotificationService;
import com.example.project.global.GlobalExceptionHandler;
import com.example.project.member.domain.Users;

/**
 * 알림 API. 실제 로그인 principal 타입은 Users 이므로(ApplicationConfig.userDetailsService),
 * Spring 처럼 파라미터 타입이 맞을 때만 principal 을 주입하는 resolver 로 확인한다.
 */
class NotificationControllerTest {

    private final NotificationService service = mock(NotificationService.class);
    private final Users me = Users.builder().userId(7L).build();

    private MockMvc mvc(Users loginUser) {
        HandlerMethodArgumentResolver principal = new HandlerMethodArgumentResolver() {
            @Override
            public boolean supportsParameter(MethodParameter parameter) {
                return parameter.hasParameterAnnotation(AuthenticationPrincipal.class);
            }

            @Override
            public Object resolveArgument(MethodParameter p, ModelAndViewContainer m, NativeWebRequest r,
                    WebDataBinderFactory b) {
                // AuthenticationPrincipalArgumentResolver 와 같이 타입이 안 맞으면 null
                return (loginUser != null && p.getParameterType().isInstance(loginUser)) ? loginUser : null;
            }
        };
        return MockMvcBuilders.standaloneSetup(new NotificationController(service))
                .setControllerAdvice(new GlobalExceptionHandler())
                .setCustomArgumentResolvers(principal)
                .build();
    }

    @Test
    void 로그인_사용자의_알림_목록을_조회한다() throws Exception {
        when(service.getNotifications(7L)).thenReturn(List.of());

        mvc(me).perform(get("/api/notifications")).andExpect(status().isOk());
        verify(service).getNotifications(7L);
    }

    @Test
    void 비로그인_목록_조회는_403() throws Exception {
        mvc(null).perform(get("/api/notifications")).andExpect(status().isForbidden());
    }

    @Test
    void 본인_알림_읽음은_200_타인은_403() throws Exception {
        mvc(me).perform(patch("/api/notifications/1/read")).andExpect(status().isOk());
        verify(service).markAsRead(1L, 7L);

        doThrow(new AccessDeniedException("본인 알림만 읽음 처리할 수 있습니다.")).when(service).markAsRead(2L, 7L);
        mvc(me).perform(patch("/api/notifications/2/read")).andExpect(status().isForbidden());
    }
}
