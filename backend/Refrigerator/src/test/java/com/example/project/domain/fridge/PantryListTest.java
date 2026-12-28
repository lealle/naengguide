package com.example.project.domain.fridge;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verify;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.util.concurrent.atomic.AtomicLong;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import com.example.project.domain.fridge.domain.FridgeItem;
import com.example.project.domain.fridge.domain.PantryItem;
import com.example.project.domain.fridge.repository.FridgeItemRepository;
import com.example.project.domain.fridge.repository.PantryItemRepository;
import com.example.project.global.ai.GeminiClient;
import com.example.project.member.domain.Users;
import com.example.project.member.repository.UsersRepository;

/** 조미료 목록에는 회원이 직접 고른 것만 있어야 한다. 실제 HTTP 진입점과 H2 로 확인하고 AI 호출만 가짜로 바꾼다. */
@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:pantry-list;MODE=Oracle;DB_CLOSE_DELAY=-1")
@AutoConfigureMockMvc
@ActiveProfiles("test")
class PantryListTest {

    private static final AtomicLong SEQUENCE = new AtomicLong();
    private static final String RECIPE = """
            {"recipes": [{"title": "구운 삼겹살", "summary": "굽기만 한다", "estimatedMinutes": 15,
              "difficulty": "EASY", "ingredients": ["삼겹살"], "steps": ["굽는다"]}]}
            """;

    @Autowired private MockMvc mvc;
    @Autowired private UsersRepository usersRepository;
    @Autowired private PantryItemRepository pantryItemRepository;
    @Autowired private FridgeItemRepository fridgeItemRepository;
    @MockBean private GeminiClient geminiClient;

    private Users me;

    @BeforeEach
    void setUp() {
        long n = SEQUENCE.incrementAndGet();
        me = usersRepository.save(Users.builder().nickname("pantry" + n).email("pantry" + n + "@test").build());
        given(geminiClient.generateText(anyString())).willReturn(RECIPE);
        given(geminiClient.extractJsonObject(anyString())).willReturn(RECIPE);
    }

    @Test
    void 처음_조회하면_고른_적_없는_조미료가_들어_있지_않다() throws Exception {
        mvc.perform(get("/api/fridge/pantry").with(loginAs(me)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    void 모두_지운_뒤_다시_조회해도_조미료가_되살아나지_않는다() throws Exception {
        PantryItem salt = pantryItemRepository.save(new PantryItem(me.getUserId(), "소금"));

        mvc.perform(delete("/api/fridge/pantry/" + salt.getPantryItemId()).with(loginAs(me)))
                .andExpect(status().isOk());

        mvc.perform(get("/api/fridge/pantry").with(loginAs(me)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    void 고른_조미료는_그대로_조회된다() throws Exception {
        mvc.perform(post("/api/fridge/pantry").with(loginAs(me)).contentType(MediaType.APPLICATION_JSON)
                .content("{\"itemName\": \"된장\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ok").value(true));

        mvc.perform(get("/api/fridge/pantry").with(loginAs(me)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].itemName").value("된장"));
    }

    @Test
    void 조미료가_없는_회원의_추천_요청에는_없다고_적고_목록에도_저장하지_않는다() throws Exception {
        haveInFridge("삼겹살");

        recommend();

        assertThat(sentPantryLine()).isEqualTo("팬트리: (없음)");
        assertThat(pantryItemRepository.findActiveByUserId(me.getUserId())).isEmpty();
    }

    @Test
    void 추천_요청에는_회원이_고른_조미료만_들어간다() throws Exception {
        haveInFridge("삼겹살");
        pantryItemRepository.save(new PantryItem(me.getUserId(), "된장"));

        recommend();

        assertThat(sentPantryLine()).isEqualTo("팬트리: 된장");
    }

    private void haveInFridge(String name) {
        fridgeItemRepository.save(FridgeItem.create(me, null, name, BigDecimal.ONE, "개", null, null));
    }

    private void recommend() throws Exception {
        mvc.perform(get("/api/fridge/recommend").with(loginAs(me)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.recipes[0].title").value("구운 삼겹살"));
    }

    private String sentPantryLine() {
        ArgumentCaptor<String> prompt = ArgumentCaptor.forClass(String.class);
        verify(geminiClient).generateText(prompt.capture());
        return prompt.getValue().lines().map(String::trim)
                .filter(line -> line.startsWith("팬트리:")).findFirst().orElseThrow();
    }

    private static RequestPostProcessor loginAs(Users user) {
        return authentication(new UsernamePasswordAuthenticationToken(user, null, user.getAuthorities()));
    }
}
