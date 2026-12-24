package com.example.project.domain.groupbuy;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.net.URI;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.support.TransactionTemplate;

import com.amazonaws.services.s3.AmazonS3;
import com.example.project.domain.fridge.domain.FoodCategory;
import com.example.project.domain.fridge.repository.FoodCategoryRepository;
import com.example.project.domain.groupbuy.domain.GroupBuyPost;
import com.example.project.domain.groupbuy.dto.GroupBuyPostCreateRequest;
import com.example.project.domain.groupbuy.repository.GroupBuyPostRepository;
import com.example.project.domain.groupbuy.service.GroupBuyPostService;
import com.example.project.global.neighborhood.Neighborhood;
import com.example.project.global.neighborhood.NeighborhoodRepository;
import com.example.project.member.domain.Users;
import com.example.project.member.repository.UsersRepository;

/**
 * 공구 참여와 공구 채팅방 입장을 실제 HTTP 진입점·서비스·H2 트랜잭션으로 확인한다.
 * 요청마다 별도 스레드와 트랜잭션을 쓰므로 테스트 메서드에 @Transactional 을 붙이지 않는다.
 */
@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:groupbuy-join;MODE=Oracle;DB_CLOSE_DELAY=-1")
@AutoConfigureMockMvc
@ActiveProfiles("test")
class GroupBuyJoinIntegrationTest {

    private static final int CONCURRENT_REQUESTS = 8;
    private static final AtomicLong SEQUENCE = new AtomicLong();

    @Autowired private MockMvc mvc;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private UsersRepository usersRepository;
    @Autowired private FoodCategoryRepository categoryRepository;
    @Autowired private NeighborhoodRepository neighborhoodRepository;
    @Autowired private GroupBuyPostRepository postRepository;
    @Autowired private GroupBuyPostService postService;
    @Autowired private TransactionTemplate transaction;
    @MockBean private AmazonS3 amazonS3; // 외부 저장소만 가짜

    private FoodCategory category;
    private Neighborhood neighborhood;
    private Users author;

    @BeforeEach
    void setUp() throws Exception {
        when(amazonS3.getUrl(any(), any())).thenReturn(URI.create("http://s3.test/image.jpg").toURL());
        category = categoryRepository.save(FoodCategory.create(1L, "육류"));
        neighborhood = neighborhoodRepository.save(new Neighborhood(11110L, "서울특별시", "종로구"));
        author = newUser();
    }

    // ---------- 참여 결과 계약 ----------

    @Test
    void 참여하면_200과_완료_메시지를_주고_참여자와_인원이_함께_는다() throws Exception {
        Long postId = newPost(15);

        join(postId, newUser()).andExpect(status().isOk()).andExpect(content().string("참여 신청이 완료되었습니다."));

        assertParticipants(postId, 1);
    }

    @Test
    void 정원이_찬_공구는_성공이_아닌_오류로_응답한다() throws Exception {
        Long postId = newPost(2);
        join(postId, newUser()).andExpect(status().isOk());

        join(postId, newUser())
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("GROUP_BUY_FULL"))
                .andExpect(jsonPath("$.message").value("모집 인원이 마감되었습니다."));

        assertParticipants(postId, 1);
        assertThat(postStatus(postId)).isEqualTo("CLOSED");
    }

    @Test
    void 작성자가_자기_글에_참여하면_오류로_응답한다() throws Exception {
        Long postId = newPost(15);

        join(postId, author)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("GROUP_BUY_OWN_POST"));

        assertParticipants(postId, 0);
    }

    @Test
    void 이미_참여한_사람의_재신청은_성공이고_인원은_그대로다() throws Exception {
        Long postId = newPost(2);
        Users member = newUser();
        join(postId, member).andExpect(status().isOk());

        // 정원이 찬 뒤에도 확정 참여자는 마감 오류가 아니라 참여 중 응답을 받는다.
        join(postId, member).andExpect(status().isOk()).andExpect(content().string("이미 참여 중인 공동구매입니다."));

        assertParticipants(postId, 1);
    }

    // ---------- 동시성 ----------

    @RepeatedTest(5)
    void 마지막_한_자리에_동시에_신청하면_한_명만_참여한다() throws Exception {
        Long postId = newPost(2);
        List<Users> applicants = new ArrayList<>();
        for (int i = 0; i < CONCURRENT_REQUESTS; i++) {
            applicants.add(newUser());
        }

        List<Integer> statuses = concurrently(applicants, user -> join(postId, user));

        assertParticipants(postId, 1);
        assertThat(statuses).filteredOn(s -> s == 200).hasSize(1);
        assertThat(statuses).filteredOn(s -> s == 400).hasSize(CONCURRENT_REQUESTS - 1);
        assertThat(postStatus(postId)).isEqualTo("CLOSED");
    }

    @RepeatedTest(5)
    void 같은_사람이_동시에_여러_번_신청해도_한_번만_참여된다() throws Exception {
        Long postId = newPost(15);
        Users member = newUser();

        List<Integer> statuses = concurrently(sameUser(member), user -> join(postId, user));

        assertParticipants(postId, 1);
        assertThat(statuses).containsOnly(200);
    }

    @RepeatedTest(5)
    void 자리가_남은_공구에_동시에_신청하면_모두_참여되고_인원이_맞는다() throws Exception {
        Long postId = newPost(15);
        List<Users> applicants = new ArrayList<>();
        for (int i = 0; i < CONCURRENT_REQUESTS; i++) {
            applicants.add(newUser());
        }

        List<Integer> statuses = concurrently(applicants, user -> join(postId, user));

        assertParticipants(postId, CONCURRENT_REQUESTS);
        assertThat(statuses).containsOnly(200);
    }

    // ---------- 글 수정과 참여가 겹칠 때 ----------

    @RepeatedTest(5)
    void 글_수정이_커밋되기_전에_마지막_자리가_확정돼도_인원과_마감이_유지된다() throws Exception {
        Long postId = newPost(2);

        transaction.executeWithoutResult(tx -> {
            postService.updatePostWithImages(postId, edit("새 제목"), null, author);
            assertThat(joinInOtherThread(postId)).isEqualTo(200);
        });

        assertParticipants(postId, 1);
        assertThat(postStatus(postId)).isEqualTo("CLOSED");
        assertThat(title(postId)).isEqualTo("새 제목");
        join(postId, newUser())
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("GROUP_BUY_FULL"));
        assertParticipants(postId, 1);
    }

    @Test
    void 이미지를_올리고_지우는_동안에도_다른_사람이_참여할_수_있다() throws Exception {
        Long postId = newPost(3);
        update(postId, "처음 제목", "old.jpg").andExpect(status().isOk());
        List<Integer> joinedDuringS3 = Collections.synchronizedList(new ArrayList<>());
        when(amazonS3.putObject(any(), any(), any(), any())).thenAnswer(call -> {
            joinedDuringS3.add(joinInOtherThread(postId));
            return null;
        });
        doAnswer(call -> {
            joinedDuringS3.add(joinInOtherThread(postId));
            return null;
        }).when(amazonS3).deleteObject(any(), any());

        update(postId, "새 제목", "new.jpg").andExpect(status().isOk());

        assertThat(joinedDuringS3).as("업로드·삭제 중 참여한 응답").containsExactly(200, 200);
        assertParticipants(postId, 2);
        assertThat(postStatus(postId)).isEqualTo("CLOSED");
        assertThat(title(postId)).isEqualTo("새 제목");
        assertThat(imageNames(postId)).containsExactly("new.jpg");
        verify(amazonS3).deleteObject(any(), contains("old.jpg"));
    }

    @RepeatedTest(5)
    void 이미지_수정과_참여가_한꺼번에_몰려도_교착_없이_모두_반영된다() throws Exception {
        int joins = CONCURRENT_REQUESTS / 2;
        Long postId = newPost(joins + 1);
        update(postId, "처음 제목", "old.jpg").andExpect(status().isOk());
        List<Users> users = new ArrayList<>();
        for (int i = 0; i < joins; i++) {
            users.add(author); // 작성자는 수정, 나머지는 참여
            users.add(newUser());
        }

        List<Integer> statuses = concurrently(users,
                user -> user == author ? update(postId, "새 제목", "new.jpg") : join(postId, user));

        assertThat(statuses).containsOnly(200);
        assertParticipants(postId, joins);
        assertThat(postStatus(postId)).isEqualTo("CLOSED");
        assertThat(title(postId)).isEqualTo("새 제목");
        assertThat(imageNames(postId)).containsExactly("new.jpg");
    }

    @Test
    void 수정이_롤백되면_기존_이미지_파일을_지우지_않는다() throws Exception {
        Long postId = newPost(15);
        update(postId, "처음 제목", "old.jpg").andExpect(status().isOk());

        transaction.executeWithoutResult(tx -> {
            postService.updatePostWithImages(postId, edit("새 제목"), List.of(image("new.jpg")), author);
            tx.setRollbackOnly();
        });

        verify(amazonS3, never()).deleteObject(any(), any());
        assertThat(title(postId)).isEqualTo("처음 제목");
        assertThat(imageNames(postId)).containsExactly("old.jpg");
    }

    @Test
    void 기존_이미지_파일_정리에_실패해도_수정은_성공이다() throws Exception {
        Long postId = newPost(15);
        update(postId, "처음 제목", "old.jpg").andExpect(status().isOk());
        doThrow(new IllegalStateException("삭제 실패")).when(amazonS3).deleteObject(any(), any());

        update(postId, "새 제목", "new.jpg").andExpect(status().isOk());

        assertThat(title(postId)).isEqualTo("새 제목");
        assertThat(imageNames(postId)).containsExactly("new.jpg");
    }

    // ---------- 채팅방 ----------

    @Test
    void 참여하지_않은_사람은_공구_채팅방을_만들_수_없다() throws Exception {
        Long postId = newPost(15);

        enterChat(postId, newUser()).andExpect(status().isForbidden());

        assertThat(roomCount(postId)).isZero();
    }

    @Test
    void 참여하지_않은_사람은_이미_있는_공구_채팅방에_들어갈_수_없다() throws Exception {
        Long postId = newPost(15);
        enterChat(postId, author).andExpect(status().isOk());

        enterChat(postId, newUser()).andExpect(status().isForbidden());

        assertThat(memberRoles(postId)).containsExactly("OWNER");
    }

    @Test
    void 정원_마감으로_거절된_사람은_공구_채팅방에_들어갈_수_없다() throws Exception {
        Long postId = newPost(2);
        enterChat(postId, author).andExpect(status().isOk());
        join(postId, newUser()).andExpect(status().isOk());
        Users rejected = newUser();
        join(postId, rejected).andExpect(status().isBadRequest());

        enterChat(postId, rejected).andExpect(status().isForbidden());

        assertThat(memberRoles(postId)).containsExactly("OWNER");
    }

    @Test
    void 작성자와_확정_참여자는_같은_방에_들어가고_다시_들어가도_멤버가_늘지_않는다() throws Exception {
        Long postId = newPost(15);
        Users member = newUser();
        join(postId, member).andExpect(status().isOk());

        String authorRoom = enterChat(postId, author).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        String memberRoom = enterChat(postId, member).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        String authorAgain = enterChat(postId, author).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        String memberAgain = enterChat(postId, member).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();

        assertThat(List.of(memberRoom, authorAgain, memberAgain)).containsOnly(authorRoom);
        assertThat(roomCount(postId)).isEqualTo(1);
        assertThat(memberRoles(postId)).containsExactlyInAnyOrder("OWNER", "PARTICIPANT");
    }

    @Test
    void 참여자가_먼저_방을_열어도_방장은_작성자다() throws Exception {
        Long postId = newPost(15);
        Users member = newUser();
        join(postId, member).andExpect(status().isOk());

        enterChat(postId, member).andExpect(status().isOk());
        assertThat(memberRoles(postId)).containsExactly("PARTICIPANT");

        enterChat(postId, author).andExpect(status().isOk());
        assertThat(memberRoles(postId)).containsExactlyInAnyOrder("OWNER", "PARTICIPANT");
    }

    @RepeatedTest(5)
    void 같은_사람이_동시에_입장해도_방과_멤버는_하나다() throws Exception {
        Long postId = newPost(15);

        List<Integer> statuses = concurrently(sameUser(author), user -> enterChat(postId, user));

        assertThat(roomCount(postId)).isEqualTo(1);
        assertThat(memberRoles(postId)).containsExactly("OWNER");
        assertThat(statuses).containsOnly(200);
    }

    // ---------- 도우미 ----------

    private Users newUser() {
        long n = SEQUENCE.incrementAndGet();
        return usersRepository.save(Users.builder().nickname("user" + n).email("user" + n + "@test").build());
    }

    private Long newPost(int maxParticipants) {
        return postRepository.save(GroupBuyPost.builder()
                .user(author).category(category).neighborhood(neighborhood)
                .title("삼겹살 공구").status("OPEN").maxParticipants(maxParticipants)
                .build()).getPostId();
    }

    private ResultActions join(Long postId, Users user) throws Exception {
        return postAs("/api/group-buy/" + postId + "/join", user);
    }

    /** 수정 트랜잭션과 다른 스레드·트랜잭션에서 새 사용자가 참여를 끝낸 뒤 상태 코드를 돌려준다. */
    private int joinInOtherThread(Long postId) {
        ExecutorService thread = Executors.newSingleThreadExecutor();
        try {
            return thread.submit(() -> join(postId, newUser()).andReturn().getResponse().getStatus())
                    .get(10, TimeUnit.SECONDS);
        } catch (Exception e) {
            throw new AssertionError("다른 스레드의 참여가 끝나지 않았습니다.", e);
        } finally {
            thread.shutdownNow();
        }
    }

    private static GroupBuyPostCreateRequest edit(String title) {
        return new GroupBuyPostCreateRequest(title, "새 설명", 20000, "새 장소", null,
                LocalDate.of(2027, 1, 1), LocalDate.of(2027, 1, 10), 37.5, 127.0);
    }

    private static MockMultipartFile image(String name) {
        return new MockMultipartFile("files", name, "image/jpeg", new byte[] {1});
    }

    private ResultActions update(Long postId, String title, String imageName) throws Exception {
        return mvc.perform(multipart("/api/group-buy/" + postId + "/update")
                .file(image(imageName))
                .param("postDto", "{\"title\":\"" + title + "\"}")
                .with(authentication(new UsernamePasswordAuthenticationToken(author, null, author.getAuthorities()))));
    }

    private ResultActions enterChat(Long postId, Users user) throws Exception {
        return postAs("/api/chat/room/group-buy/" + postId, user);
    }

    private ResultActions postAs(String path, Users user) throws Exception {
        return mvc.perform(post(path).with(
                authentication(new UsernamePasswordAuthenticationToken(user, null, user.getAuthorities()))));
    }

    private static List<Users> sameUser(Users user) {
        return Collections.nCopies(CONCURRENT_REQUESTS, user);
    }

    @FunctionalInterface
    private interface Request {
        ResultActions send(Users user) throws Exception;
    }

    /** 사용자마다 스레드 하나를 두고 한꺼번에 출발시켜 응답 상태 코드를 모은다. */
    private List<Integer> concurrently(List<Users> users, Request request) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(users.size());
        try {
            CountDownLatch ready = new CountDownLatch(users.size());
            CountDownLatch start = new CountDownLatch(1);
            List<Future<Integer>> futures = new ArrayList<>();
            for (Users user : users) {
                futures.add(pool.submit(() -> {
                    ready.countDown();
                    start.await();
                    return request.send(user).andReturn().getResponse().getStatus();
                }));
            }
            assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
            long startedAt = System.nanoTime();
            start.countDown();

            List<Integer> statuses = new ArrayList<>();
            for (Future<Integer> future : futures) {
                statuses.add(future.get(30, TimeUnit.SECONDS));
            }
            System.out.printf("동시 요청 %d건 %.1fms 상태=%s%n", users.size(),
                    (System.nanoTime() - startedAt) / 1_000_000.0, statuses);
            return statuses;
        } finally {
            pool.shutdownNow();
        }
    }

    /** 참여자 행 수와 글의 현재 인원(작성자 1명 포함)이 함께 맞는지 확인한다. */
    private void assertParticipants(Long postId, int expected) {
        Integer rows = jdbc.queryForObject(
                "select count(*) from groupbuy_participants where post_id = ?", Integer.class, postId);
        Integer current = jdbc.queryForObject(
                "select current_participants from groupbuy_posts where post_id = ?", Integer.class, postId);
        assertThat(List.of(rows, current)).as("[참여자 행 수, 현재 인원]").containsExactly(expected, expected + 1);
    }

    private String postStatus(Long postId) {
        return jdbc.queryForObject("select status from groupbuy_posts where post_id = ?", String.class, postId);
    }

    private String title(Long postId) {
        return jdbc.queryForObject("select title from groupbuy_posts where post_id = ?", String.class, postId);
    }

    /** 글에 연결된 이미지의 원본 파일명 */
    private List<String> imageNames(Long postId) {
        return jdbc.queryForList("select original_name from groupbuy_post_images where post_id = ? order by sort_order",
                String.class, postId);
    }

    private int roomCount(Long postId) {
        return jdbc.queryForObject("select count(*) from chat_rooms where post_id = ?", Integer.class, postId);
    }

    private List<String> memberRoles(Long postId) {
        return jdbc.queryForList("select m.role from chat_room_members m "
                + "join chat_rooms r on r.room_id = m.room_id where r.post_id = ?", String.class, postId);
    }
}
