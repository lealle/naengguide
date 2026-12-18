package com.example.project.global.config;

import java.util.ArrayList;
import java.util.List;

import org.springframework.boot.context.properties.ConfigurationProperties;

import lombok.Getter;
import lombok.Setter;

/**
 * 허용 출처 설정 한 곳. HTTP CORS(WebConfig)와 웹소켓(WebSocketConfig)이 같이 쓴다.
 * 예: app.cors.allowed-origins=https://naengguide.example,https://admin.naengguide.example
 * 패턴 허용(Spring allowedOriginPatterns 문법): http://localhost:*
 */
@Getter
@Setter
@ConfigurationProperties(prefix = "app.cors")
public class CorsProperties {
    private List<String> allowedOrigins = new ArrayList<>();
}
