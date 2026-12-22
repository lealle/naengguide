package com.example.project.domain.expense.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.boot.test.mock.mockito.SpyBean;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import com.example.project.domain.expense.service.ReceiptGeminiClient;
import com.example.project.domain.expense.service.ReceiptService;
import com.example.project.member.domain.Users;

/**
 * 영수증 업로드(Gemini 유료 호출)는 로그인 사용자만.
 * 전체 컨텍스트(H2 테스트 프로필) + 실제 보안 체인. Gemini 클라이언트는 mock.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ReceiptAuthTest {

    @Autowired MockMvc mvc;
    @MockBean ReceiptGeminiClient receiptGeminiClient;
    @SpyBean ReceiptService receiptService;

    private static MockMultipartFile image() {
        return new MockMultipartFile("file", "r.jpg", "image/jpeg", new byte[] {1});
    }

    @Test
    void 비로그인_영수증_업로드는_401이고_서비스와_gemini를_부르지_않는다() throws Exception {
        // W5: 비로그인은 401 (기존 403)
        mvc.perform(multipart("/api/receipt/upload").file(image())).andExpect(status().isUnauthorized());

        verify(receiptService, never()).processReceiptImage(any(), any());
        verify(receiptGeminiClient, never()).analyzeReceiptImage(any());
    }

    @Test
    void 로그인_사용자는_업로드할_수_있다() throws Exception {
        Users me = Users.builder().userId(7L).email("me@test").build();
        doReturn(42L).when(receiptService).processReceiptImage(any(), eq(7L));

        mvc.perform(multipart("/api/receipt/upload").file(image())
                        .with(authentication(new UsernamePasswordAuthenticationToken(me, null, me.getAuthorities()))))
                .andExpect(status().isOk())
                .andExpect(content().string("42"));

        verify(receiptService).processReceiptImage(any(), eq(7L));
    }
}
