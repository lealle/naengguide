package com.example.project.domain.expense.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;

import java.util.Map;
import java.util.TreeMap;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.boot.test.mock.mockito.SpyBean;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import com.example.project.domain.expense.service.ReceiptGeminiClient;
import com.example.project.domain.expense.service.ReceiptService;
import com.example.project.member.domain.Users;

/**
 * 영수증 업로드 사용자별 횟수 제한. 테스트 한도: 1시간에 5회.
 * 같은 사용자가 100번 보내면 서비스(→ OCR·Gemini 유료 호출)는 5번만 불려야 한다.
 */
@SpringBootTest(properties = {
        "app.rate-limit.receipt.capacity=5",
        "app.rate-limit.receipt.period=PT1H" })
@AutoConfigureMockMvc
@ActiveProfiles("test")
@DirtiesContext
class ReceiptRateLimitTest {

    @Autowired MockMvc mvc;
    @MockBean ReceiptGeminiClient receiptGeminiClient;
    @SpyBean ReceiptService receiptService;

    private static RequestPostProcessor loginAs(long userId) {
        Users u = Users.builder().userId(userId).email(userId + "@test").build();
        return authentication(new UsernamePasswordAuthenticationToken(u, null, u.getAuthorities()));
    }

    private MvcResult upload(long userId) throws Exception {
        return mvc.perform(multipart("/api/receipt/upload")
                .file(new MockMultipartFile("file", "r.jpg", "image/jpeg", new byte[] {1}))
                .with(loginAs(userId))).andReturn();
    }

    @Test
    void 같은_사용자가_100번_보내면_한도_5번만_처리하고_나머지는_429() throws Exception {
        doReturn(1L).when(receiptService).processReceiptImage(any(), eq(100L));
        Map<Integer, Integer> statuses = new TreeMap<>();
        MvcResult last = null;
        for (int i = 0; i < 100; i++) {
            last = upload(100L);
            statuses.merge(last.getResponse().getStatus(), 1, Integer::sum);
        }
        System.err.println("[ReceiptRateLimit] 100 requests => " + statuses);

        verify(receiptService, times(5)).processReceiptImage(any(), eq(100L));
        assertThat(statuses).containsEntry(200, 5).containsEntry(429, 95);
        assertThat(last.getResponse().getHeader("Retry-After")).isNotBlank();
        assertThat(last.getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8)).contains("TOO_MANY_REQUESTS", "\"success\":false", "잠시 후 다시 시도해 주세요");
    }

    @Test
    void 한도는_사용자별로_따로_센다() throws Exception {
        doReturn(1L).when(receiptService).processReceiptImage(any(), eq(201L));
        doReturn(1L).when(receiptService).processReceiptImage(any(), eq(202L));
        for (int i = 0; i < 5; i++) {
            assertThat(upload(201L).getResponse().getStatus()).isEqualTo(200);
        }
        assertThat(upload(201L).getResponse().getStatus()).isEqualTo(429);
        assertThat(upload(202L).getResponse().getStatus()).isEqualTo(200);
    }
}
