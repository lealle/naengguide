package com.example.project.member;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import com.amazonaws.services.s3.AmazonS3;
import com.example.project.domain.chat.domain.ChatMessage;
import com.example.project.domain.chat.domain.ChatRoom;
import com.example.project.domain.chat.domain.ChatRoomMember;
import com.example.project.domain.chat.dto.ChatRoomType;
import com.example.project.domain.chat.repository.ChatMessageRepository;
import com.example.project.domain.chat.repository.ChatRoomMemberRepository;
import com.example.project.domain.chat.repository.ChatRoomRepository;
import com.example.project.domain.expense.domain.Expense;
import com.example.project.domain.expense.domain.ReceiptItem;
import com.example.project.domain.expense.domain.ReceiptScan;
import com.example.project.domain.expense.repository.ExpenseRepository;
import com.example.project.domain.fridge.domain.FoodCategory;
import com.example.project.domain.fridge.repository.FoodCategoryRepository;
import com.example.project.domain.groupbuy.domain.GroupBuyPost;
import com.example.project.domain.groupbuy.domain.GroupBuyPostImage;
import com.example.project.domain.groupbuy.repository.GroupBuyPostImageRepository;
import com.example.project.domain.groupbuy.repository.GroupBuyPostRepository;
import com.example.project.global.image.ImageUploadResponse;
import com.example.project.global.neighborhood.Neighborhood;
import com.example.project.global.neighborhood.NeighborhoodRepository;
import com.example.project.member.domain.Users;
import com.example.project.member.repository.UsersRepository;
import com.example.project.security.config.JwtService;
import com.example.project.security.token.Token;
import com.example.project.security.token.TokenRepository;
import com.example.project.security.token.TokenType;
import com.fasterxml.jackson.databind.ObjectMapper;

/** 회원 탈퇴를 실제 로그인 토큰과 HTTP 진입점, H2로 확인한다. */
@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:withdrawal;MODE=Oracle;DB_CLOSE_DELAY=-1")
@AutoConfigureMockMvc
@ActiveProfiles("test")
class WithdrawalIntegrationTest {

    private static final String PASSWORD = "test-password-1";
    /** 구글로 가입한 계정의 비밀번호 칸에 들어가는 구분값 */
    private static final String GOOGLE = "google_oauth_user_no_password";
    private static final AtomicLong SEQUENCE = new AtomicLong();

    @Autowired private MockMvc mvc;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private ObjectMapper json;
    @Autowired private PasswordEncoder encoder;
    @Autowired private JwtService jwtService;
    @Autowired private TokenRepository tokens;
    @Autowired private UsersRepository users;
    @Autowired private FoodCategoryRepository categories;
    @Autowired private NeighborhoodRepository neighborhoods;
    @Autowired private GroupBuyPostRepository posts;
    @Autowired private GroupBuyPostImageRepository postImages;
    @Autowired private ExpenseRepository expenses;
    @Autowired private ChatRoomRepository rooms;
    @Autowired private ChatRoomMemberRepository roomMembers;
    @Autowired private ChatMessageRepository messages;
    @MockBean private AmazonS3 amazonS3; // 외부 저장소만 가짜

    private FoodCategory category;
    private Neighborhood neighborhood;

    @BeforeEach
    void setUp() {
        category = categories.save(FoodCategory.create(1L, "육류"));
        neighborhood = neighborhoods.save(new Neighborhood(11110L, "서울특별시", "종로구"));
    }

    // ---------- 본인 확인 ----------

    @Test
    void 비밀번호가_없거나_틀리면_탈퇴하지_않는다() throws Exception {
        Login me = login(newUser(PASSWORD));

        withdraw(me, null).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("PASSWORD_REQUIRED"));
        withdraw(me, "wrong").andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("PASSWORD_MISMATCH"));

        assertThat(users.findByEmail(me.email())).get().extracting(Users::getDelflag).isEqualTo("N");
    }

    @Test
    void 구글_계정은_비밀번호_없이_탈퇴한다() throws Exception {
        Login me = login(newUser(GOOGLE));

        withdraw(me, null).andExpect(status().isOk());

        assertThat(users.findByEmail(me.email()).isPresent()).isFalse();
    }

    // ---------- 계정 ----------

    @Test
    void 탈퇴하면_개인정보를_지우고_로그인이_모두_막힌다() throws Exception {
        Login me = login(newUser(PASSWORD));

        withdraw(me, PASSWORD).andExpect(status().isOk());

        Users left = users.findById(me.id()).orElseThrow();
        assertThat(left.getEmail()).isNotEqualTo(me.email());
        assertThat(left.getNickname()).isEqualTo("탈퇴한 사용자");
        assertThat(left.getDelflag()).isEqualTo("Y");
        assertThat(left.getDeletedate()).isEqualTo(LocalDate.now());
        assertThat(encoder.matches(PASSWORD, left.getPassword())).isFalse();
        assertThat(left).extracting(Users::getGender, Users::getAge, Users::getZipCode, Users::getAddressBase,
                Users::getAddressDetail, Users::getAddress, Users::getMonthlyFoodBudget, Users::getFcmToken,
                Users::getProfileImage).containsOnlyNulls();

        mvc.perform(get("/api/user/me").header("Authorization", "Bearer " + me.access()))
                .andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/auth/refresh-token").header("Authorization", "Bearer " + me.refresh()))
                .andExpect(status().isUnauthorized());
        assertThat(count("token", "memberid", me)).isZero();
        verify(amazonS3).deleteObject(any(), eq("profiles/" + me.id()));
    }

    @Test
    void 같은_이메일로_다시_가입할_수_있다() throws Exception {
        Login me = login(newUser(PASSWORD));
        withdraw(me, PASSWORD).andExpect(status().isOk());

        Users again = users.saveAndFlush(Users.builder().email(me.email()).nickname("다시").build());

        assertThat(again.getUserId()).isNotEqualTo(me.id());
    }

    @Test
    void 사진_파일을_지우지_못해도_탈퇴는_끝난다() throws Exception {
        doThrow(new RuntimeException("S3 오류")).when(amazonS3).deleteObject(any(), any());
        Login me = login(newUser(PASSWORD));

        withdraw(me, PASSWORD).andExpect(status().isOk());

        assertThat(users.findByEmail(me.email()).isPresent()).isFalse();
    }

    // ---------- 개인 기록 ----------

    @Test
    void 내_기록만_모두_지운다() throws Exception {
        Login me = login(newUser(PASSWORD));
        Login other = login(newUser(PASSWORD));
        addRecords(me);
        addRecords(other);

        withdraw(me, PASSWORD).andExpect(status().isOk());

        Map<String, String> tables = Map.of("fridge_items", "user_id", "expenses", "user_id", "receipt_scans", "user_id",
                "user_details", "user_id", "user_allergies", "user_id", "user_settings", "user_id",
                "notifications", "user_id", "post_favorites", "user_id", "recommendation_logs", "user_id");
        tables.forEach((table, column) -> {
            assertThat(count(table, column, me)).as(table).isZero();
            assertThat(count(table, column, other)).as(table + " (다른 사람)").isEqualTo(1);
        });
        assertThat(count("pantry_items", "user_id", me)).isZero();
        assertThat(count("pantry_items", "user_id", other)).isEqualTo(1);
        assertThat(jdbc.queryForObject("select count(*) from email_auth where email = ?", Long.class, me.email())).isZero();
        assertThat(jdbc.queryForObject("select count(*) from signup_tickets where email = ?", Long.class, me.email())).isZero();
    }

    // ---------- 공동구매 ----------

    @Test
    void 참여자가_없는_내_글은_사진과_채팅방까지_지운다() throws Exception {
        Login me = login(newUser(PASSWORD));
        Login other = login(newUser(PASSWORD));
        Long postId = newPost(me, 15, LocalDate.now().plusDays(3));
        postImages.save(GroupBuyPostImage.builder().post(posts.findById(postId).orElseThrow()).user(user(me))
                .res(image("groupbuy/" + postId)).sortOrder(1).build());
        mvcPost("/api/group-buy/" + postId + "/favorite", other).andExpect(status().isOk());
        ChatRoom room = rooms.save(ChatRoom.builder().post(posts.findById(postId).orElseThrow())
                .type(ChatRoomType.GROUP_BUY).roomName("[공구] 글").build());
        join(room, me);
        say(room, me, "안녕하세요");

        withdraw(me, PASSWORD).andExpect(status().isOk());

        assertThat(posts.findById(postId)).isEmpty();
        assertThat(rooms.findById(room.getRoomId())).isEmpty();
        verify(amazonS3).deleteObject(any(), eq("groupbuy/" + postId));
    }

    @Test
    void 참여자가_있는_내_글은_이름만_지우고_남기며_새_참여를_받지_않는다() throws Exception {
        Login me = login(newUser(PASSWORD));
        Login member = login(newUser(PASSWORD));
        Login late = login(newUser(PASSWORD));
        Long postId = newPost(me, 15, LocalDate.now().plusDays(3));
        mvcPost("/api/group-buy/" + postId + "/join", member).andExpect(status().isOk());

        withdraw(me, PASSWORD).andExpect(status().isOk());

        assertThat(posts.findById(postId)).get().extracting(GroupBuyPost::getStatus).isEqualTo("CLOSED");
        mvc.perform(get("/api/group-buy/" + postId).header("Authorization", "Bearer " + member.access()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.authorNickname").value("탈퇴한 사용자"));
        mvcPost("/api/group-buy/" + postId + "/join", late).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("GROUP_BUY_FULL"));
    }

    @Test
    void 참여_중인_공구에서는_빠지고_자리가_다시_열린다() throws Exception {
        Login author = login(newUser(PASSWORD));
        Login me = login(newUser(PASSWORD));
        Long postId = newPost(author, 2, LocalDate.now().plusDays(3));
        mvcPost("/api/group-buy/" + postId + "/join", me).andExpect(status().isOk());

        withdraw(me, PASSWORD).andExpect(status().isOk());

        GroupBuyPost post = posts.findById(postId).orElseThrow();
        assertThat(post.getCurrentParticipants()).isEqualTo(1);
        assertThat(post.getStatus()).isEqualTo("OPEN");
        assertThat(count("groupbuy_participants", "user_id", me)).isZero();
    }

    @Test
    void 이미_끝난_공구의_참여_기록은_남는다() throws Exception {
        Login author = login(newUser(PASSWORD));
        Login me = login(newUser(PASSWORD));
        Long postId = newPost(author, 2, LocalDate.now().minusDays(1));
        mvcPost("/api/group-buy/" + postId + "/join", me).andExpect(status().isOk());

        withdraw(me, PASSWORD).andExpect(status().isOk());

        GroupBuyPost post = posts.findById(postId).orElseThrow();
        assertThat(post.getCurrentParticipants()).isEqualTo(2);
        assertThat(post.getStatus()).isEqualTo("CLOSED");
    }

    // ---------- 채팅 ----------

    @Test
    void 대화는_상대에게_남고_내_이름은_지워진다() throws Exception {
        Login me = login(newUser(PASSWORD));
        Login other = login(newUser(PASSWORD));
        ChatRoom room = rooms.save(ChatRoom.builder().type(ChatRoomType.PERSONAL)
                .roomName(user(me).getNickname() + "님과의 대화").build());
        join(room, me);
        join(room, other);
        say(room, me, "안녕하세요");

        withdraw(me, PASSWORD).andExpect(status().isOk());

        assertThat(roomMembers.existsByRoomRoomIdAndUserUserId(room.getRoomId(), me.id())).isFalse();
        assertThat(roomMembers.existsByRoomRoomIdAndUserUserId(room.getRoomId(), other.id())).isTrue();
        assertThat(messages.findByRoomRoomIdOrderByCreatedAtAsc(room.getRoomId())).hasSize(1);
        assertThat(rooms.findById(room.getRoomId())).get().extracting(ChatRoom::getRoomName)
                .isEqualTo("탈퇴한 사용자님과의 대화");
    }

    @Test
    void 나만_남은_대화방은_지운다() throws Exception {
        Login me = login(newUser(PASSWORD));
        ChatRoom room = rooms.save(ChatRoom.builder().type(ChatRoomType.PERSONAL).roomName("방").build());
        join(room, me);
        say(room, me, "안녕하세요");

        withdraw(me, PASSWORD).andExpect(status().isOk());

        assertThat(rooms.findById(room.getRoomId())).isEmpty();
    }

    @Test
    void 비밀번호가_틀리면_아무것도_지우지_않는다() throws Exception {
        Login me = login(newUser(PASSWORD));
        addRecords(me);

        withdraw(me, "wrong").andExpect(status().isBadRequest());

        assertThat(count("fridge_items", "user_id", me)).isEqualTo(1);
        assertThat(count("token", "memberid", me)).isEqualTo(1);
        verify(amazonS3, never()).deleteObject(any(), eq("profiles/" + me.id()));
    }

    // ---------- 준비 ----------

    private record Login(Long id, String email, String access, String refresh) {
    }

    private Users newUser(String password) {
        long n = SEQUENCE.incrementAndGet();
        Users user = users.save(Users.builder().nickname("회원" + n).email("member" + n + "@test").gender("F").age(30)
                .zipCode("00000").addressBase("서울").addressDetail("1층").address("서울 1층").monthlyFoodBudget(100)
                .fcmToken("fcm" + n).neighborhood(neighborhood).password(encoder.encode(password)).build());
        user.updateProfileImage(image("profiles/" + user.getUserId()));
        return users.save(user);
    }

    private static ImageUploadResponse image(String key) {
        return ImageUploadResponse.builder().imageUrl("http://s3.test/" + key).s3Key(key).originalName("a.jpg").build();
    }

    private Login login(Users user) {
        String access = jwtService.generateToken(user);
        tokens.save(Token.builder().user(user).token(access).tokenType(TokenType.BEARER).build());
        return new Login(user.getUserId(), user.getEmail(), access, jwtService.generateRefreshToken(user));
    }

    private Users user(Login login) {
        return users.findById(login.id()).orElseThrow();
    }

    private ResultActions withdraw(Login login, String password) throws Exception {
        var request = post("/api/user/delete").header("Authorization", "Bearer " + login.access());
        if (password != null) {
            request.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of("password", password)));
        }
        return mvc.perform(request);
    }

    private ResultActions mvcPost(String path, Login login) throws Exception {
        return mvc.perform(post(path).header("Authorization", "Bearer " + login.access()));
    }

    private Long newPost(Login author, int maxParticipants, LocalDate enddate) {
        return posts.save(GroupBuyPost.builder().user(user(author)).category(category).neighborhood(neighborhood)
                .title("삼겹살 공구").status("OPEN").maxParticipants(maxParticipants).enddate(enddate).build()).getPostId();
    }

    private void join(ChatRoom room, Login login) {
        roomMembers.save(ChatRoomMember.builder().room(room).user(user(login)).build());
    }

    private void say(ChatRoom room, Login login, String content) {
        messages.save(ChatMessage.builder().room(room).sender(user(login)).content(content).build());
    }

    /** 개인 기록 표마다 한 줄씩 넣는다. 만드는 코드가 없는 표(설정, 추천 기록 등)도 있어 SQL로 넣는다. */
    private void addRecords(Login login) {
        Long id = login.id();
        jdbc.update("insert into fridge_items(fridge_item_id, user_id, raw_name, status) values (?, ?, '우유', 'ACTIVE')", id, id);
        jdbc.update("insert into pantry_items(pantry_item_id, user_id, item_name, delflag, enrolldate) "
                + "values (?, ?, '소금', 'N', current_timestamp)", id, id);
        ReceiptScan receipt = ReceiptScan.builder().user(user(login)).ocrTextRaw("영수증").totalAmount(1000L)
                .items(new ArrayList<>()).build();
        receipt.getItems().add(ReceiptItem.builder().itemName("우유").receipt(receipt).build());
        expenses.save(Expense.builder().amount(1000L).title("장보기").user(user(login)).receiptScan(receipt).build());
        jdbc.update("insert into user_details(user_id) values (?)", id);
        jdbc.update("insert into user_allergies(user_id, allergies) values (?, '땅콩')", id);
        jdbc.update("insert into user_settings(user_id, push_enabled, expiry_alert_enabled, expiry_threshold_days, "
                + "groupbuy_alert_enabled) values (?, true, true, 3, true)", id);
        jdbc.update("insert into notifications(type, title, body, target_type, user_id) values ('EXPIRY', '알림', '내용', 'NONE', ?)", id);
        Long postId = newPost(login(newUser(PASSWORD)), 15, null);
        jdbc.update("insert into post_favorites(user_id, post_id) values (?, ?)", id, postId);
        jdbc.update("insert into recipes(name, instructions) values ('국', '끓인다')");
        jdbc.update("insert into recommendation_logs(input_snapshot, user_id, recipe_id) "
                + "values ('입력', ?, (select max(recipe_id) from recipes))", id);
        jdbc.update("insert into email_auth(email, auth_code, expiration_time) values (?, '123456', current_timestamp)", login.email());
        jdbc.update("insert into signup_tickets(email, token_hash, expires_at) values (?, 'hash', current_timestamp)", login.email());
    }

    private long count(String table, String column, Login login) {
        return jdbc.queryForObject("select count(*) from " + table + " where " + column + " = ?", Long.class, login.id());
    }
}
