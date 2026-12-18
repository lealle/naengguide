package com.example.project.global.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

/**
 * Clova OCR 를 직접 부르는 공개 엔드포인트(/api/ocr/text, /api/ocr/all)가 없어야 한다.
 * OcrClient 자체는 영수증 처리(ReceiptGeminiClient)가 쓰므로 남는다 — 여기서는 mock.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class OcrEndpointRemovedTest {

    @Autowired MockMvc mvc;
    @Autowired RequestMappingHandlerMapping handlerMapping;
    @MockBean OcrClient ocrClient;

    private static MockMultipartFile image() {
        return new MockMultipartFile("file", "a.jpg", "image/jpeg", new byte[] {1});
    }

    @Test
    void ocr_경로를_처리하는_핸들러가_없다() {
        assertThat(handlerMapping.getHandlerMethods().keySet())
                .noneMatch(info -> info.getPatternValues().stream().anyMatch(p -> p.startsWith("/api/ocr")));
    }

    @Test
    void 비로그인_ocr_요청은_성공하지_않고_ocr_클라이언트를_부르지_않는다() throws Exception {
        when(ocrClient.getTextOnly(any())).thenReturn("text");
        when(ocrClient.getAllData(any())).thenReturn("{}");

        int text = mvc.perform(multipart("/api/ocr/text").file(image())).andReturn().getResponse().getStatus();
        int all = mvc.perform(multipart("/api/ocr/all").file(image())).andReturn().getResponse().getStatus();

        System.err.println("[OcrEndpointRemovedTest] status text=" + text + " all=" + all);
        assertThat(text).isNotEqualTo(200);
        assertThat(all).isNotEqualTo(200);
        verify(ocrClient, never()).getTextOnly(any());
        verify(ocrClient, never()).getAllData(any());
    }
}
