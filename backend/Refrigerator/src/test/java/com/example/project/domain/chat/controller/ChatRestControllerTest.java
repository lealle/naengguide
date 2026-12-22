package com.example.project.domain.chat.controller;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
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

import com.example.project.domain.chat.service.ChatService;
import com.example.project.global.GlobalExceptionHandler;
import com.example.project.member.domain.Users;

/** 채팅 이력 API 가 로그인 사용자 기준으로 권한을 확인하고, 비멤버에게 403 을 주는지 확인한다. */
class ChatRestControllerTest {

    private final ChatService chatService = mock(ChatService.class);

    private MockMvc mvc(Users loginUser) {
        HandlerMethodArgumentResolver principal = new HandlerMethodArgumentResolver() {
            @Override
            public boolean supportsParameter(MethodParameter parameter) {
                return parameter.hasParameterAnnotation(AuthenticationPrincipal.class);
            }

            @Override
            public Object resolveArgument(MethodParameter parameter, ModelAndViewContainer mav,
                    NativeWebRequest request, WebDataBinderFactory binderFactory) {
                return loginUser;
            }
        };
        return MockMvcBuilders.standaloneSetup(new ChatRestController(chatService))
                .setControllerAdvice(new GlobalExceptionHandler())
                .setCustomArgumentResolvers(principal)
                .build();
    }

    @Test
    void 비멤버는_403() throws Exception {
        when(chatService.getMessages(1L, 8L)).thenThrow(new AccessDeniedException("채팅방 참여자가 아닙니다."));

        mvc(Users.builder().userId(8L).build())
                .perform(get("/api/chat/room/1/messages"))
                .andExpect(status().isForbidden());
    }

    @Test
    void 멤버는_200() throws Exception {
        when(chatService.getMessages(1L, 7L)).thenReturn(List.of());

        mvc(Users.builder().userId(7L).build())
                .perform(get("/api/chat/room/1/messages"))
                .andExpect(status().isOk());
    }
}
