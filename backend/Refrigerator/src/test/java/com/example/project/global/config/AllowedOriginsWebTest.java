package com.example.project.global.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;

import java.util.LinkedHashMap;
import java.util.Map;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.web.socket.server.support.OriginHandshakeInterceptor;
import org.springframework.web.socket.server.support.WebSocketHttpRequestHandler;
import org.springframework.web.servlet.handler.SimpleUrlHandlerMapping;
import org.springframework.context.ApplicationContext;

/**
 * 전체 컨텍스트에서 HTTP CORS 사전 요청과 웹소켓 엔드포인트의 허용 출처를 확인한다.
 * test 프로필, app.cors.allowed-origins 미설정 → 로컬 기본값.
 */
@SpringBootTest(properties = "app.cors.allowed-origins=https://app.naengguide.test")
@AutoConfigureMockMvc
@ActiveProfiles("test")
class AllowedOriginsWebTest {

    @Autowired MockMvc mvc;
    @Autowired ApplicationContext context;

    private static final Map<String, String> RECORD = new LinkedHashMap<>();

    @AfterAll
    static void print() {
        RECORD.forEach((k, v) -> System.err.println("[AllowedOrigins] " + k + " => " + v));
    }

    private int preflight(String origin) throws Exception {
        MvcResult r = mvc.perform(options("/api/recipes/1")
                .header("Origin", origin)
                .header("Access-Control-Request-Method", "GET")).andReturn();
        RECORD.put("CORS preflight Origin=" + origin, r.getResponse().getStatus() + " ACAO="
                + r.getResponse().getHeader("Access-Control-Allow-Origin"));
        return r.getResponse().getStatus();
    }

    @Test
    void 설정된_출처의_CORS_사전요청은_허용() throws Exception {
        assertThat(preflight("https://app.naengguide.test")).isEqualTo(200);
    }

    @Test
    void 다른_출처의_CORS_사전요청은_거부() throws Exception {
        assertThat(preflight("https://evil.example")).isEqualTo(403);
    }

    @Test
    void 웹소켓_엔드포인트도_같은_출처만_허용() {
        WebSocketHttpRequestHandler handler = context.getBeansOfType(SimpleUrlHandlerMapping.class).values().stream()
                .map(m -> m.getUrlMap().get("/ws-stomp"))
                .filter(WebSocketHttpRequestHandler.class::isInstance)
                .map(WebSocketHttpRequestHandler.class::cast)
                .findFirst().orElseThrow();
        OriginHandshakeInterceptor origin = handler.getHandshakeInterceptors().stream()
                .filter(OriginHandshakeInterceptor.class::isInstance)
                .map(OriginHandshakeInterceptor.class::cast)
                .findFirst().orElseThrow();
        RECORD.put("WS allowedOriginPatterns", String.valueOf(origin.getAllowedOriginPatterns()));
        assertThat(origin.getAllowedOriginPatterns()).containsExactly("https://app.naengguide.test");
    }
}
