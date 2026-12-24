package com.example.project.domain.fridge;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.concurrent.atomic.AtomicLong;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import com.example.project.domain.fridge.domain.FoodCategory;
import com.example.project.domain.fridge.domain.Items;
import com.example.project.domain.fridge.domain.PantryItem;
import com.example.project.domain.fridge.repository.FoodCategoryRepository;
import com.example.project.domain.fridge.repository.ItemsRepository;
import com.example.project.domain.fridge.repository.PantryItemRepository;
import com.example.project.member.domain.Users;
import com.example.project.member.repository.UsersRepository;

/** 냉장고 재료와 기본 재료는 로그인한 본인 것만 바꿀 수 있는지 실제 HTTP 진입점과 H2 로 확인한다. */
@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:fridge-owner;MODE=Oracle;DB_CLOSE_DELAY=-1")
@AutoConfigureMockMvc
@ActiveProfiles("test")
class FridgeOwnerAccessTest {

    private static final AtomicLong SEQUENCE = new AtomicLong();

    @Autowired private MockMvc mvc;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private UsersRepository usersRepository;
    @Autowired private ItemsRepository itemsRepository;
    @Autowired private FoodCategoryRepository categoryRepository;
    @Autowired private PantryItemRepository pantryItemRepository;

    private Users me;
    private Users other;
    private Long itemId;

    @BeforeEach
    void setUp() {
        me = newUser();
        other = newUser();
        categoryRepository.save(FoodCategory.create(1L, "육류"));
        itemId = itemsRepository.save(Items.create("삼겹살", 1L, 5L)).getId();
    }

    @Test
    void 여러_재료를_넣을_때_본문의_사용자_번호는_무시하고_내_냉장고에_넣는다() throws Exception {
        mvc.perform(post("/api/fridge/ingredients/multi").with(loginAs(me)).contentType(MediaType.APPLICATION_JSON)
                .content(multiBody(other.getUserId())))
                .andExpect(status().isOk());

        assertThat(fridgeCount(other)).isZero();
        assertThat(fridgeCount(me)).isEqualTo(1);
    }

    @Test
    void 비로그인으로_여러_재료를_넣으면_401() throws Exception {
        mvc.perform(post("/api/fridge/ingredients/multi").contentType(MediaType.APPLICATION_JSON)
                .content(multiBody(other.getUserId())))
                .andExpect(status().isUnauthorized());

        assertThat(fridgeCount(other)).isZero();
    }

    @Test
    void 남의_기본_재료를_지우면_404이고_그대로_남는다() throws Exception {
        PantryItem item = pantryItemRepository.save(new PantryItem(other.getUserId(), "소금"));

        mvc.perform(delete("/api/fridge/pantry/" + item.getPantryItemId()).with(loginAs(me)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"));

        assertThat(pantryItemRepository.findActiveByUserId(other.getUserId())).hasSize(1);
    }

    @Test
    void 내_기본_재료는_지울_수_있다() throws Exception {
        PantryItem item = pantryItemRepository.save(new PantryItem(me.getUserId(), "설탕"));

        mvc.perform(delete("/api/fridge/pantry/" + item.getPantryItemId()).with(loginAs(me)))
                .andExpect(status().isOk());

        assertThat(pantryItemRepository.findActiveByUserId(me.getUserId())).isEmpty();
    }

    private String multiBody(Long userId) {
        return """
                {"userId": %d, "items": [{"inputName": "삼겹살", "itemId": %d, "quantity": 1, "unit": "개",
                  "purchaseDate": "2026-12-24"}]}
                """.formatted(userId, itemId);
    }

    private int fridgeCount(Users user) {
        return jdbc.queryForObject("select count(*) from FRIDGE_ITEMS where USER_ID = ?", Integer.class, user.getUserId());
    }

    private Users newUser() {
        long n = SEQUENCE.incrementAndGet();
        return usersRepository.save(Users.builder().nickname("fridge" + n).email("fridge" + n + "@test").build());
    }

    private static RequestPostProcessor loginAs(Users user) {
        return authentication(new UsernamePasswordAuthenticationToken(user, null, user.getAuthorities()));
    }
}
