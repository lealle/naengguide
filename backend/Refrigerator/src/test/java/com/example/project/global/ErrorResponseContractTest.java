package com.example.project.global;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import java.util.LinkedHashMap;
import java.util.Map;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.AuthenticationCredentialsNotFoundException;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.RequestBuilder;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.example.project.global.exception.CustomException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import jakarta.persistence.EntityNotFoundException;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;

/**
 * 에러 응답 계약. 대표 요청 묶음마다 상태 코드와 본문(JSON code·message·traceId)을 고정하고,
 * 응답 본문에 내부 정보(예외 클래스명·SQL·스택)가 나가지 않는지 확인한다.
 * 전체 컨텍스트(H2 테스트 프로필) + 실제 GlobalExceptionHandler.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(ErrorResponseContractTest.ErrorSamples.class)
// W5 이후 "/api/**" 는 기본 인증 필요. 이 테스트는 컨트롤러 단계 예외 → 응답 계약이 대상이라 로그인 상태로 호출한다.
// (보안 단계의 401/403 계약은 SecurityDefaultAuthTest 가 검증)
@WithMockUser
class ErrorResponseContractTest {

    @TestConfiguration
    @RestController
    static class ErrorSamples {
        record Body(@NotBlank String name) {}

        @GetMapping("/api/__errors/param")
        String param(@RequestParam("q") String q) { return q; }

        @PostMapping("/api/__errors/json")
        String json(@RequestBody Body body) { return body.name(); }

        @PostMapping("/api/__errors/valid")
        String valid(@Valid @RequestBody Body body) { return body.name(); }

        @GetMapping("/api/__errors/type/{id}")
        String type(@PathVariable("id") Long id) { return String.valueOf(id); }

        @GetMapping("/api/__errors/auth")
        String auth() { throw new AuthenticationCredentialsNotFoundException("no token in SecurityContext"); }

        @GetMapping("/api/__errors/denied")
        String denied() { throw new AccessDeniedException("본인만 가능합니다."); }

        @GetMapping("/api/__errors/entity")
        String entity() { throw new EntityNotFoundException("해당 내역을 찾을 수 없습니다."); }

        @GetMapping("/api/__errors/optional")
        String optional() { return java.util.Optional.<String>empty().orElseThrow(); }

        @GetMapping("/api/__errors/domain")
        String domain() { throw new RuntimeException("본인 게시글만 삭제할 수 있습니다."); }

        @GetMapping("/api/__errors/npe")
        String npe() { String s = null; return s.trim(); }

        @GetMapping("/api/__errors/sql")
        String sql() {
            throw new DataIntegrityViolationException(
                    "could not execute statement; SQL [insert into users (email) values (?)]; constraint [UK_EMAIL]");
        }

        @GetMapping("/api/__errors/number")
        String number(@RequestParam("n") Integer n) { return String.valueOf(n); }

        @GetMapping("/api/__errors/custom")
        String custom() { throw new CustomException("이미 신청했습니다.", "ALREADY_APPLIED"); }

        @GetMapping("/api/__errors/checked")
        String checked() throws java.io.IOException { throw new java.io.IOException("disk path C:/secret"); }

        @GetMapping("/api/__errors/blank")
        String blank() { throw new RuntimeException(" "); }
    }

    @Autowired MockMvc mvc;
    private final ObjectMapper om = new ObjectMapper();

    /** 수정 전/후 비교용 기록: 케이스 → "상태 | 본문" */
    private static final Map<String, String> RECORD = new LinkedHashMap<>();

    private MvcResult call(String name, RequestBuilder request) throws Exception {
        MvcResult r = mvc.perform(request).andReturn();
        RECORD.put(name, r.getResponse().getStatus() + " | " + r.getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8));
        return r;
    }

    private JsonNode json(MvcResult r) throws Exception {
        return om.readTree(r.getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8));
    }

    private static boolean leaksInternals(MvcResult r) throws Exception {
        String body = r.getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
        return body.matches("(?s).*(Exception|SQL|insert into|constraint|\\bat [a-z]+\\.[a-z]+|java\\.|org\\.).*");
    }

    private void assertError(MvcResult r, int status, String code) throws Exception {
        assertThat(r.getResponse().getStatus()).isEqualTo(status);
        JsonNode body = json(r);
        assertThat(body.path("success").asBoolean(true)).isFalse();
        assertThat(body.path("code").asText()).isEqualTo(code);
        assertThat(body.path("message").asText()).isNotBlank();
        assertThat(body.path("traceId").asText()).isNotBlank();
        assertThat(leaksInternals(r)).as("내부 정보 노출: %s", r.getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8)).isFalse();
    }

    @AfterAll
    static void printRecord() {
        RECORD.forEach((k, v) -> System.err.println("[ErrorContract] " + k + " => " + v));
    }

    @Test
    void 없는_경로는_404() throws Exception {
        assertError(call("없는 경로", get("/api/no-such-path")), 404, "NOT_FOUND");
    }

    @Test
    void 깨진_JSON은_400() throws Exception {
        assertError(call("깨진 JSON", post("/api/__errors/json").contentType(MediaType.APPLICATION_JSON).content("{bad")),
                400, "INVALID_REQUEST");
    }

    @Test
    void 검증_실패는_400_필드_메시지() throws Exception {
        MvcResult r = call("검증 실패(@Valid)",
                post("/api/__errors/valid").contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"\"}"));
        assertError(r, 400, "INVALID_REQUEST");
        assertThat(json(r).path("message").asText()).contains("name");
    }

    @Test
    void 필수_파라미터_누락은_400() throws Exception {
        assertError(call("필수 파라미터 누락", get("/api/__errors/param")), 400, "INVALID_REQUEST");
    }

    @Test
    void 타입이_맞지_않는_경로변수는_400() throws Exception {
        assertError(call("경로변수 타입 오류", get("/api/__errors/type/abc")), 400, "INVALID_REQUEST");
    }

    @Test
    void 인증_없음은_401() throws Exception {
        assertError(call("인증 없음(컨트롤러에서 발생)", get("/api/__errors/auth")), 401, "UNAUTHORIZED");
    }

    @Test
    void 권한_없음은_403() throws Exception {
        assertError(call("권한 없음", get("/api/__errors/denied")), 403, "FORBIDDEN");
    }

    @Test
    void 없는_리소스는_404() throws Exception {
        assertError(call("없는 리소스(EntityNotFound)", get("/api/__errors/entity")), 404, "NOT_FOUND");
    }

    @Test
    void orElseThrow_빈_결과는_404() throws Exception {
        assertError(call("없는 리소스(orElseThrow)", get("/api/__errors/optional")), 404, "NOT_FOUND");
    }

    @Test
    void 도메인에서_직접_던진_RuntimeException은_400_메시지_유지() throws Exception {
        MvcResult r = call("도메인 RuntimeException", get("/api/__errors/domain"));
        assertError(r, 400, "BAD_REQUEST");
        assertThat(json(r).path("message").asText()).isEqualTo("본인 게시글만 삭제할 수 있습니다.");
    }

    @Test
    void 예상_못한_예외는_500_내부_메시지_없음() throws Exception {
        assertError(call("NPE", get("/api/__errors/npe")), 500, "INTERNAL_SERVER_ERROR");
    }

    @Test
    void DB_예외는_500_SQL_노출_없음() throws Exception {
        assertError(call("DB 제약 위반(SQL 포함 메시지)", get("/api/__errors/sql")), 500, "INTERNAL_SERVER_ERROR");
    }

    @Test
    void 타입이_맞지_않는_요청_파라미터는_400() throws Exception {
        assertError(call("파라미터 타입 오류", get("/api/__errors/number").param("n", "abc")), 400, "INVALID_REQUEST");
    }

    @Test
    void CustomException은_400_코드와_메시지_유지() throws Exception {
        MvcResult r = call("CustomException", get("/api/__errors/custom"));
        assertError(r, 400, "ALREADY_APPLIED");
        assertThat(json(r).path("message").asText()).isEqualTo("이미 신청했습니다.");
    }

    @Test
    void 지원하지_않는_요청_방식은_405() throws Exception {
        assertError(call("요청 방식 오류", post("/api/__errors/param")), 405, "METHOD_NOT_ALLOWED");
    }

    @Test
    void 지원하지_않는_콘텐츠_형식은_415() throws Exception {
        assertError(call("콘텐츠 형식 오류", post("/api/__errors/json").contentType(MediaType.TEXT_PLAIN).content("a")),
                415, "UNSUPPORTED_MEDIA_TYPE");
    }

    @Test
    void 검사_예외는_500_내부_메시지_없음() throws Exception {
        MvcResult r = call("IOException", get("/api/__errors/checked"));
        assertError(r, 500, "INTERNAL_SERVER_ERROR");
        assertThat(json(r).path("message").asText()).doesNotContain("secret");
    }

    @Test
    void 메시지가_비어_있으면_상태_설명으로_채운다() throws Exception {
        assertError(call("빈 메시지", get("/api/__errors/blank")), 400, "BAD_REQUEST");
    }
}
