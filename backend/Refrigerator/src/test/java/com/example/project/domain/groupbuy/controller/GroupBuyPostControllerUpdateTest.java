package com.example.project.domain.groupbuy.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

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

import com.example.project.domain.groupbuy.service.GroupBuyPostService;
import com.example.project.global.GlobalExceptionHandler;
import com.example.project.member.domain.Users;
import com.fasterxml.jackson.databind.ObjectMapper;

/** 공구 글 수정 API: 타인 403, 잘못된 JSON 400 을 구분하는지 확인한다. */
class GroupBuyPostControllerUpdateTest {

    private final GroupBuyPostService service = mock(GroupBuyPostService.class);
    private final Users other = Users.builder().userId(8L).build();

    private MockMvc mvc() {
        GroupBuyPostController controller =
                new GroupBuyPostController(service, new ObjectMapper().findAndRegisterModules());
        HandlerMethodArgumentResolver principal = new HandlerMethodArgumentResolver() {
            @Override
            public boolean supportsParameter(MethodParameter parameter) {
                return parameter.hasParameterAnnotation(AuthenticationPrincipal.class);
            }

            @Override
            public Object resolveArgument(MethodParameter p, ModelAndViewContainer m, NativeWebRequest r,
                    WebDataBinderFactory b) {
                return other;
            }
        };
        return MockMvcBuilders.standaloneSetup(controller)
                .setControllerAdvice(new GlobalExceptionHandler())
                .setCustomArgumentResolvers(principal)
                .build();
    }

    @Test
    void 타인이_수정하면_403() throws Exception {
        doThrow(new AccessDeniedException("본인 게시글만 수정할 수 있습니다."))
                .when(service).updatePostWithImages(eq(1L), any(), any(), any());

        mvc().perform(multipart("/api/group-buy/1/update").param("postDto", "{\"title\":\"x\"}"))
                .andExpect(status().isForbidden());
    }

    @Test
    void 잘못된_JSON_은_400() throws Exception {
        mvc().perform(multipart("/api/group-buy/1/update").param("postDto", "{not json"))
                .andExpect(status().isBadRequest());
    }
}
