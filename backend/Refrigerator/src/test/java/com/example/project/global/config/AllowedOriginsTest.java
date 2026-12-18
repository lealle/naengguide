package com.example.project.global.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

/** app.cors.allowed-origins 한 곳에서 HTTP CORS·웹소켓 허용 출처를 정한다. */
class AllowedOriginsTest {

    private static AllowedOrigins resolve(List<String> configured, String... profiles) {
        MockEnvironment env = new MockEnvironment();
        env.setActiveProfiles(profiles);
        CorsProperties props = new CorsProperties();
        props.setAllowedOrigins(configured);
        return AllowedOrigins.resolve(props, env);
    }

    @Test
    void 설정값이_있으면_그대로_쓴다() {
        assertThat(resolve(List.of("https://naengguide.example"), "prod").patterns())
                .containsExactly("https://naengguide.example");
    }

    @Test
    void 운영_프로필에서_비어_있으면_기동을_멈춘다() {
        assertThatThrownBy(() -> resolve(List.of(), "prod"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("app.cors.allowed-origins");
    }

    @Test
    void 로컬_개발_프로필에서_비어_있으면_로컬_주소만_허용한다() {
        assertThat(resolve(List.of(), "local").patterns())
                .containsExactly("http://localhost:*", "http://127.0.0.1:*");
        assertThat(resolve(null).patterns())
                .containsExactly("http://localhost:*", "http://127.0.0.1:*");
    }

    @Test
    void 와일드카드_전체_허용은_거부한다() {
        assertThatThrownBy(() -> resolve(List.of("*"), "local"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("*");
    }
}
