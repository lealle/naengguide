package com.example.project.domain.recipe.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import org.hibernate.resource.jdbc.spi.StatementInspector;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.BeanUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.transaction.support.TransactionTemplate;

import com.example.project.domain.fridge.domain.FridgeItem;
import com.example.project.domain.fridge.domain.Items;
import com.example.project.domain.recipe.domain.Recipe;
import com.example.project.domain.recipe.domain.RecipeIngredient;
import com.example.project.domain.recipe.domain.UserDetail;
import com.example.project.domain.recipe.service.RecipeAiClient;
import com.example.project.global.image.ImageUploadResponse;
import com.example.project.global.image.S3ImageService;
import com.example.project.member.domain.Users;
import com.example.project.security.user.Role;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import jakarta.persistence.EntityManager;

/**
 * 레시피 조회 두 경로의 비로그인 공개 계약과 로그인 개인화.
 * 실제 보안 설정, RecipeService, JPA(H2)를 통과하고 외부 연동(AI, S3)만 가짜.
 * 개인 데이터 접근 여부는 실제로 실행된 SQL 로 확인한다.
 */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:recipe-public-read;MODE=Oracle;DB_CLOSE_DELAY=-1",
        "spring.jpa.properties.hibernate.session_factory.statement_inspector="
                + "com.example.project.domain.recipe.controller.RecipePublicReadTest$SqlRecorder"
})
@AutoConfigureMockMvc
@ActiveProfiles("test")
class RecipePublicReadTest {

    private static final String BASIC = "/api/recipes/{recipeId}";
    private static final String DETAILS = "/api/recipes/{recipeId}/details/{userId}";
    private static final String IMAGE_URL = "https://img.test/stew.jpg";

    public static class SqlRecorder implements StatementInspector {
        static final Queue<String> STATEMENTS = new ConcurrentLinkedQueue<>();

        @Override
        public String inspect(String sql) {
            STATEMENTS.add(sql.toLowerCase());
            return sql;
        }
    }

    @Autowired MockMvc mvc;
    @Autowired EntityManager em;
    @Autowired TransactionTemplate tx;
    @MockBean RecipeAiClient recipeAiClient;
    @MockBean S3ImageService s3ImageService;

    private final ObjectMapper om = new ObjectMapper();

    private Users user;
    private Users allergicUser;
    private Long recipeId;
    private Long recipeWithoutImageId;

    /** 필수 재료 2개(돼지고기, 대파) 중 user 의 냉장고에는 돼지고기만 있다. allergicUser 는 돼지고기 알러지. */
    @BeforeEach
    void setUp() {
        tx.executeWithoutResult(s -> {
            Items pork = Items.create("돼지고기", 1L, 3L);
            em.persist(pork);
            user = saveUser(List.of());
            allergicUser = saveUser(List.of("돼지고기"));
            em.persist(FridgeItem.create(user, pork, "돼지고기", BigDecimal.ONE, "개", null, null));
            recipeId = saveRecipe(pork, true);
            recipeWithoutImageId = saveRecipe(pork, false);
        });
        when(recipeAiClient.generatePersonalTip(any(), any(), any())).thenReturn("맞춤 팁");
        SqlRecorder.STATEMENTS.clear();
    }

    @ParameterizedTest
    @ValueSource(strings = {BASIC, DETAILS})
    void 비로그인은_공개_기본_정보만_받고_개인_데이터와_AI를_쓰지_않는다(String path) throws Exception {
        // 경로의 userId 는 실제로 있는 알러지 사용자. 그 정보를 읽었다면 400 이 된다.
        JsonNode body = getOk(path, recipeId, allergicUser.getUserId());

        assertPublicInfo(body, recipeId);
        assertThat(body.path("imageUrl").asText()).isEqualTo(IMAGE_URL);
        assertNoPersonalization(body);
        assertNoPersonalDataAccess();
    }

    @ParameterizedTest
    @ValueSource(strings = {BASIC, DETAILS})
    void 비로그인은_이미지가_없는_레시피도_조회한다(String path) throws Exception {
        JsonNode body = getOk(path, recipeWithoutImageId, user.getUserId());

        assertPublicInfo(body, recipeWithoutImageId);
        assertThat(body.get("imageUrl").isNull()).isTrue();
        assertNoPersonalization(body);
        assertNoPersonalDataAccess();
    }

    @Test
    void 비로그인_상세는_경로의_사용자가_없어도_조회한다() throws Exception {
        assertPublicInfo(getOk(DETAILS, recipeId, -1L), recipeId);
        assertNoPersonalDataAccess();
    }

    @ParameterizedTest
    @ValueSource(strings = {BASIC, DETAILS})
    void 없는_레시피는_비로그인도_기존처럼_400(String path) throws Exception {
        assertThat(call(path, -1L, user.getUserId()).getStatus()).isEqualTo(400);
        verifyNoInteractions(recipeAiClient);
    }

    @Test
    void 로그인_기본_조회는_냉장고_기준_개인화를_유지한다() throws Exception {
        JsonNode body = getOk(BASIC, recipeId, null, loginAs(user));

        assertPublicInfo(body, recipeId);
        assertThat(body.path("imageUrl").asText()).isEqualTo(IMAGE_URL);
        assertFridgePersonalization(body);
        assertThat(body.get("personalTip").isNull()).isTrue();
        verifyNoInteractions(recipeAiClient);
    }

    @Test
    void 로그인_상세_조회는_경로가_아닌_로그인_사용자로_개인화한다() throws Exception {
        // 경로에는 알러지 사용자의 id. 개인화 기준은 로그인한 user.
        JsonNode body = getOk(DETAILS, recipeId, allergicUser.getUserId(), loginAs(user));

        assertPublicInfo(body, recipeId);
        assertFridgePersonalization(body);
        assertThat(body.path("personalTip").asText()).isEqualTo("맞춤 팁");
        verify(recipeAiClient, times(1)).generatePersonalTip(any(), any(), any());
    }

    @Test
    void 로그인_상세_조회의_알러지_거부를_유지한다() throws Exception {
        assertThat(call(DETAILS, recipeId, user.getUserId(), loginAs(allergicUser)).getStatus()).isEqualTo(400);
        verifyNoInteractions(recipeAiClient);
    }

    @ParameterizedTest
    @ValueSource(strings = {BASIC, DETAILS})
    void 로그인_조회도_이미지가_없는_레시피를_허용한다(String path) throws Exception {
        JsonNode body = getOk(path, recipeWithoutImageId, user.getUserId(), loginAs(user));

        assertThat(body.get("imageUrl").isNull()).isTrue();
        assertFridgePersonalization(body);
    }

    @ParameterizedTest
    @ValueSource(strings = {BASIC, DETAILS})
    void 비로그인_동시_반복_조회는_모두_성공하고_부작용이_없다(String path) throws Exception {
        int threads = 8;
        int requests = 200;
        Map<Integer, Integer> statuses = new TreeMap<>();
        List<Long> micros = new ArrayList<>();
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        long startedAt = System.nanoTime();
        try {
            Callable<long[]> request = () -> {
                long t = System.nanoTime();
                int status = call(path, recipeId, user.getUserId()).getStatus();
                return new long[] {status, (System.nanoTime() - t) / 1_000};
            };
            List<Future<long[]>> results = pool.invokeAll(Collections.nCopies(requests, request));
            for (Future<long[]> result : results) {
                statuses.merge((int) result.get()[0], 1, Integer::sum);
                micros.add(result.get()[1]);
            }
        } finally {
            pool.shutdownNow();
        }
        long totalMillis = (System.nanoTime() - startedAt) / 1_000_000;
        micros.sort(null);
        System.err.printf("[RecipePublicRead] %s threads=%d requests=%d statuses=%s sql=%d total=%dms p50=%dus p95=%dus%n",
                path, threads, requests, statuses, SqlRecorder.STATEMENTS.size(), totalMillis,
                micros.get(requests / 2), micros.get(requests * 95 / 100));

        assertThat(statuses).isEqualTo(Map.of(200, requests));
        assertNoPersonalDataAccess();
        assertThat(SqlRecorder.STATEMENTS).allMatch(sql -> sql.startsWith("select"));
    }

    private Users saveUser(List<String> allergies) {
        Users saved = Users.builder().email(UUID.randomUUID() + "@test").role(Role.USER).build();
        em.persist(saved);
        UserDetail detail = newEntity(UserDetail.class);
        ReflectionTestUtils.setField(detail, "user", saved);
        ReflectionTestUtils.setField(detail, "allergies", new ArrayList<>(allergies));
        em.persist(detail);
        return saved;
    }

    private Long saveRecipe(Items pork, boolean withImage) {
        Recipe recipe = newEntity(Recipe.class);
        ReflectionTestUtils.setField(recipe, "name", "찌개");
        ReflectionTestUtils.setField(recipe, "instructions", "끓인다");
        if (withImage) {
            recipe.updateRecipeImage(ImageUploadResponse.builder().imageUrl(IMAGE_URL).s3Key("k").originalName("o").build());
        }
        recipe.getRecipeIngredients().add(ingredient(recipe, "돼지고기", pork, true));
        recipe.getRecipeIngredients().add(ingredient(recipe, "대파", null, true));
        recipe.getRecipeIngredients().add(ingredient(recipe, "후추", null, false));
        em.persist(recipe);
        return recipe.getRecipeId();
    }

    private static RecipeIngredient ingredient(Recipe recipe, String name, Items item, boolean mandatory) {
        RecipeIngredient ingredient = newEntity(RecipeIngredient.class);
        ReflectionTestUtils.setField(ingredient, "recipe", recipe);
        ReflectionTestUtils.setField(ingredient, "ingredientName", name);
        ReflectionTestUtils.setField(ingredient, "item", item);
        ReflectionTestUtils.setField(ingredient, "isMandatory", mandatory);
        return ingredient;
    }

    /** 엔티티의 기본 생성자가 protected 라서 리플렉션으로 만든다. */
    private static <T> T newEntity(Class<T> type) {
        try {
            return BeanUtils.instantiateClass(type.getDeclaredConstructor());
        } catch (NoSuchMethodException e) {
            throw new IllegalStateException(e);
        }
    }

    private static RequestPostProcessor loginAs(Users user) {
        return authentication(new UsernamePasswordAuthenticationToken(user, null, user.getAuthorities()));
    }

    private MockHttpServletResponse call(String path, Long recipeId, Long userId, RequestPostProcessor... login)
            throws Exception {
        var request = DETAILS.equals(path) ? get(path, recipeId, userId) : get(path, recipeId);
        for (RequestPostProcessor processor : login) {
            request.with(processor);
        }
        return mvc.perform(request).andReturn().getResponse();
    }

    private JsonNode getOk(String path, Long recipeId, Long userId, RequestPostProcessor... login) throws Exception {
        MockHttpServletResponse response = call(path, recipeId, userId, login);
        assertThat(response.getStatus()).isEqualTo(200);
        return om.readTree(response.getContentAsString(StandardCharsets.UTF_8));
    }

    private static void assertPublicInfo(JsonNode body, Long recipeId) {
        assertThat(body.path("recipeId").asLong()).isEqualTo(recipeId);
        assertThat(body.path("name").asText()).isEqualTo("찌개");
        assertThat(body.path("instructions").asText()).isEqualTo("끓인다");
        assertThat(body.path("ingredients").findValuesAsText("name"))
                .containsExactlyInAnyOrder("돼지고기", "대파", "후추");
    }

    private static void assertNoPersonalization(JsonNode body) {
        assertThat(body.get("personalTip").isNull()).isTrue();
        assertThat(body.get("matchRate").isNull()).isTrue();
        assertThat(body.get("missingIngredients").isArray()).isTrue();
        assertThat(body.get("missingIngredients")).isEmpty();
    }

    private static void assertFridgePersonalization(JsonNode body) {
        assertThat(body.path("matchRate").asDouble()).isEqualTo(50.0);
        assertThat(body.path("missingIngredients")).hasSize(1);
        assertThat(body.path("missingIngredients").get(0).asText()).isEqualTo("대파");
    }

    private void assertNoPersonalDataAccess() {
        assertThat(SqlRecorder.STATEMENTS).isNotEmpty()
                .noneMatch(sql -> sql.matches("(?s).*\\b(users|user_details|user_allergies|fridge_items)\\b.*"));
        verifyNoInteractions(recipeAiClient, s3ImageService);
    }
}
