package com.example.project.global.ai;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.function.Supplier;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.reactive.function.client.ClientResponse;
import org.springframework.web.reactive.function.client.WebClient;

import com.example.project.domain.fridge.service.IngredientInferClient;
import com.example.project.global.GlobalExceptionHandler;
import com.fasterxml.jackson.databind.ObjectMapper;

import reactor.core.publisher.Mono;

/** AI 서버가 실패했을 때 그쪽 응답이나 주소를 사용자에게 내보내지 않는지 확인한다. */
class AiFailureResponseTest {

    @Test
    @DisplayName("AI 서버가 거절하면 503과 정해진 문구만 보낸다")
    void hidesUpstreamError() throws Exception {
        WebClient refusing = WebClient.builder().baseUrl("http://ai.test")
                .exchangeFunction(request -> Mono.just(ClientResponse.create(HttpStatus.FORBIDDEN)
                        .body("project 12345 has no quota").build()))
                .build();

        assertThatAnswerIsPlain(refusing);
    }

    @Test
    @DisplayName("AI 서버에 연결하지 못해도 503과 정해진 문구만 보낸다")
    void hidesConnectionError() throws Exception {
        WebClient unreachable = WebClient.builder().baseUrl("http://ai.test")
                .exchangeFunction(request -> Mono.error(new java.net.ConnectException("Connection refused: ai.test")))
                .build();

        assertThatAnswerIsPlain(unreachable);
    }

    private static void assertThatAnswerIsPlain(WebClient webClient) throws Exception {
        GeminiClient gemini = new GeminiClient(webClient, new GeminiProperties("secret-key", "http://ai.test", "model"));
        IngredientInferClient infer = new IngredientInferClient(gemini, new ObjectMapper());

        MockHttpServletResponse response = MockMvcBuilders
                .standaloneSetup(new Endpoint(() -> infer.inferItemInfo("감자")))
                .setControllerAdvice(new GlobalExceptionHandler())
                .build()
                .perform(MockMvcRequestBuilders.get("/infer")).andReturn().getResponse();

        String body = response.getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
        assertThat(response.getStatus()).isEqualTo(503);
        assertThat(body).contains("잠시 후 다시 시도해 주세요")
                .doesNotContain("Gemini", "12345", "ai.test", "secret-key");
    }

    @RestController
    static class Endpoint {
        private final Supplier<?> call;

        Endpoint(Supplier<?> call) {
            this.call = call;
        }

        @GetMapping("/infer")
        Object infer() {
            return call.get();
        }
    }
}
