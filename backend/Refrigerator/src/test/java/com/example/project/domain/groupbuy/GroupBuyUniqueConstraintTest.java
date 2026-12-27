package com.example.project.domain.groupbuy;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.LocalDateTime;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.context.ActiveProfiles;

import com.example.project.domain.chat.domain.ChatRoom;
import com.example.project.domain.chat.domain.ChatRoomMember;
import com.example.project.domain.chat.dto.ChatRoomType;
import com.example.project.domain.chat.dto.MemberRole;
import com.example.project.domain.chat.repository.ChatRoomMemberRepository;
import com.example.project.domain.chat.repository.ChatRoomRepository;
import com.example.project.domain.fridge.domain.FoodCategory;
import com.example.project.domain.fridge.repository.FoodCategoryRepository;
import com.example.project.domain.groupbuy.domain.GroupBuyParticipant;
import com.example.project.domain.groupbuy.domain.GroupBuyPost;
import com.example.project.domain.groupbuy.repository.GroupBuyParticipantRepository;
import com.example.project.domain.groupbuy.repository.GroupBuyPostRepository;
import com.example.project.global.neighborhood.Neighborhood;
import com.example.project.global.neighborhood.NeighborhoodRepository;
import com.example.project.member.domain.Users;
import com.example.project.member.repository.UsersRepository;

/** 서비스의 확인을 거치지 않고 저장해도 같은 참여자와 공구 채팅방이 두 번 생기지 않아야 한다. */
@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:groupbuy-unique;MODE=Oracle;DB_CLOSE_DELAY=-1")
@ActiveProfiles("test")
class GroupBuyUniqueConstraintTest {

    private static long sequence;

    @Autowired private UsersRepository users;
    @Autowired private FoodCategoryRepository categories;
    @Autowired private NeighborhoodRepository neighborhoods;
    @Autowired private GroupBuyPostRepository posts;
    @Autowired private GroupBuyParticipantRepository participants;
    @Autowired private ChatRoomRepository rooms;
    @Autowired private ChatRoomMemberRepository members;

    private GroupBuyPost post;
    private Users member;

    @BeforeEach
    void setUp() {
        member = newUser();
        post = newPost();
    }

    @Test
    @DisplayName("같은 공구에 같은 사람을 두 번 저장할 수 없고, 다른 사람은 저장된다")
    void participantIsUniquePerPost() {
        participants.save(participant(member));

        assertThatThrownBy(() -> participants.save(participant(member)))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatCode(() -> participants.save(participant(newUser()))).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("공구 하나에 채팅방을 두 개 만들 수 없고, 공구가 없는 1:1 방은 여러 개 만들 수 있다")
    void groupBuyRoomIsUniquePerPost() {
        rooms.save(room(post, ChatRoomType.GROUP_BUY));

        assertThatThrownBy(() -> rooms.save(room(post, ChatRoomType.GROUP_BUY)))
                .isInstanceOf(DataIntegrityViolationException.class);
        rooms.save(room(null, ChatRoomType.PERSONAL));
        assertThatCode(() -> rooms.save(room(null, ChatRoomType.PERSONAL))).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("같은 채팅방에 같은 사람을 두 번 저장할 수 없고, 다른 방에는 저장된다")
    void memberIsUniquePerRoom() {
        ChatRoom room = rooms.save(room(post, ChatRoomType.GROUP_BUY));
        ChatRoom other = rooms.save(room(null, ChatRoomType.PERSONAL));
        members.save(new ChatRoomMember(member, room, MemberRole.PARTICIPANT));

        assertThatThrownBy(() -> members.save(new ChatRoomMember(member, room, MemberRole.PARTICIPANT)))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatCode(() -> members.save(new ChatRoomMember(member, other, MemberRole.OWNER)))
                .doesNotThrowAnyException();
    }

    private GroupBuyParticipant participant(Users user) {
        return GroupBuyParticipant.builder().user(user).post(post).joinedAt(LocalDateTime.now()).build();
    }

    private static ChatRoom room(GroupBuyPost post, ChatRoomType type) {
        return new ChatRoom(post, type, "방");
    }

    private Users newUser() {
        String name = "unique" + ++sequence;
        return users.save(Users.builder().nickname(name).email(name + "@example.com").build());
    }

    private GroupBuyPost newPost() {
        return posts.save(GroupBuyPost.builder().user(newUser())
                .category(categories.save(FoodCategory.create(1L, "육류")))
                .neighborhood(neighborhoods.save(new Neighborhood(11110L, "서울특별시", "종로구")))
                .title("삼겹살 공구").status("OPEN").maxParticipants(15).build());
    }
}
