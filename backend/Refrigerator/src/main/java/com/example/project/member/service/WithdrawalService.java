package com.example.project.member.service;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.UUID;

import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import com.example.project.domain.chat.dto.ChatRoomType;
import com.example.project.domain.groupbuy.domain.GroupBuyPost;
import com.example.project.domain.groupbuy.repository.GroupBuyPostRepository;
import com.example.project.global.email.EmailAddress;
import com.example.project.global.exception.CustomException;
import com.example.project.global.image.S3ImageService;
import com.example.project.member.domain.Users;
import com.example.project.member.repository.UsersRepository;
import com.example.project.security.auth.GoogleAccountMarker;

import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * 회원 탈퇴. 바로 처리하고 되돌릴 수 없다.
 * 나만 보는 기록은 지우고, 다른 사람에게도 보이는 것(채팅, 참여자가 있는 공구 글)은 이름만 지워 남긴다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class WithdrawalService {

    /** 나만 보는 기록. 다른 표를 가리키는 쪽부터 지운다. */
    private static final List<String> PERSONAL_RECORDS = List.of(
            "delete from FridgeItem f where f.user.userId = :id",
            "delete from PantryItem p where p.userId = :id",
            "delete from Expense e where e.user.userId = :id",
            "delete from ReceiptItem i where i.receipt.receiptId in "
                    + "(select r.receiptId from ReceiptScan r where r.user.userId = :id)",
            "delete from ReceiptScan r where r.user.userId = :id",
            "delete from UserDetail d where d.userId = :id",
            "delete from UserSettings s where s.userId = :id",
            "delete from Notification n where n.user.userId = :id",
            "delete from PostFavorite f where f.user.userId = :id",
            "delete from RecommendationLog l where l.user.userId = :id",
            "delete from LoginSession s where s.userId = :id",
            "delete from Token t where t.user.userId = :id");

    private final UsersRepository users;
    private final GroupBuyPostRepository posts;
    private final PasswordEncoder passwordEncoder;
    private final S3ImageService images;
    private final EntityManager em;

    @Transactional
    public void withdraw(Long userId, String password) {
        Users user = users.findByUserIdForUpdate(userId).orElseThrow();
        if (!user.isEnabled()) return; // 버튼을 두 번 눌러 이미 처리됐다
        requireOwner(user, password);

        List<String> files = new ArrayList<>();
        if (user.getProfileImage() != null) files.add(user.getProfileImage().getS3Key());

        leaveGroupBuys(userId, files);
        leaveChatRooms(user);
        PERSONAL_RECORDS.forEach(query -> run(query, Map.of("id", userId)));
        Map<String, Object> email = Map.of("email", EmailAddress.normalize(user.getEmail()));
        run("delete from EmailAuth a where a.email = :email", email);
        run("delete from SignupTicket t where t.email = :email", email);

        user.withdraw("withdrawn-" + UUID.randomUUID() + "@deleted.invalid",
                passwordEncoder.encode(UUID.randomUUID().toString()));
        deleteFilesAfterCommit(userId, files);
    }

    /** 구글로 가입한 계정에는 비밀번호가 없어 로그인 상태만으로 확인한다. */
    private void requireOwner(Users user, String password) {
        if (passwordEncoder.matches(GoogleAccountMarker.VALUE, user.getPassword())) return;
        if (password == null || password.isEmpty()) {
            throw new CustomException("비밀번호를 입력해 주세요.", "PASSWORD_REQUIRED");
        }
        if (!passwordEncoder.matches(password, user.getPassword())) {
            throw new CustomException("비밀번호가 맞지 않습니다.", "PASSWORD_MISMATCH");
        }
    }

    private void leaveGroupBuys(Long userId, List<String> files) {
        TreeSet<Long> postIds = new TreeSet<>(); // 늘 번호 순서로 잠가 서로 기다리다 멈추지 않게 한다
        postIds.addAll(em.createQuery("select p.postId from GroupBuyPost p where p.user.userId = :id", Long.class)
                .setParameter("id", userId).getResultList());
        postIds.addAll(em.createQuery("select g.post.postId from GroupBuyParticipant g join g.post p "
                + "where g.user.userId = :id and (p.enddate is null or p.enddate >= :today)", Long.class)
                .setParameter("id", userId).setParameter("today", LocalDate.now()).getResultList());

        for (Long postId : postIds) {
            posts.findByPostIdForUpdate(postId).ifPresent(post -> {
                if (!post.getUser().getUserId().equals(userId)) {
                    int left = run("delete from GroupBuyParticipant g where g.post.postId = :post and g.user.userId = :id",
                            Map.of("post", postId, "id", userId));
                    if (left > 0) post.participantLeft();
                } else if (hasParticipants(postId)) {
                    post.updateStatus("CLOSED");
                } else {
                    removePost(post, files);
                }
            });
        }
    }

    private boolean hasParticipants(Long postId) {
        return em.createQuery("select count(g) from GroupBuyParticipant g where g.post.postId = :post", Long.class)
                .setParameter("post", postId).getSingleResult() > 0;
    }

    private void removePost(GroupBuyPost post, List<String> files) {
        post.getImages().forEach(image -> files.add(image.getImageInfo().getS3Key()));
        run("delete from PostFavorite f where f.post.postId = :post", Map.of("post", post.getPostId()));
        em.createQuery("select r.roomId from ChatRoom r where r.post.postId = :post", Long.class)
                .setParameter("post", post.getPostId()).getResultList().forEach(this::removeRoom);
        posts.delete(post);
    }

    private void leaveChatRooms(Users user) {
        Long userId = user.getUserId();
        // 1:1 방 이름에는 상대 닉네임이 들어 있다
        run("update ChatRoom r set r.roomName = :new where r.type = :type and r.roomName = :old and r.roomId in "
                + "(select m.room.roomId from ChatRoomMember m where m.user.userId = :id)",
                Map.of("new", Users.WITHDRAWN_NICKNAME + "님과의 대화", "old", user.getNickname() + "님과의 대화",
                        "type", ChatRoomType.PERSONAL, "id", userId));

        List<Long> roomIds = em.createQuery("select m.room.roomId from ChatRoomMember m where m.user.userId = :id",
                Long.class).setParameter("id", userId).getResultList();
        run("delete from ChatRoomMember m where m.user.userId = :id", Map.of("id", userId));
        for (Long roomId : roomIds) {
            long members = em.createQuery("select count(m) from ChatRoomMember m where m.room.roomId = :room", Long.class)
                    .setParameter("room", roomId).getSingleResult();
            if (members == 0) removeRoom(roomId);
        }
    }

    private void removeRoom(Long roomId) {
        run("delete from ChatMessage m where m.room.roomId = :room", Map.of("room", roomId));
        run("delete from ChatRoomMember m where m.room.roomId = :room", Map.of("room", roomId));
        run("delete from ChatRoom r where r.roomId = :room", Map.of("room", roomId));
    }

    private int run(String jpql, Map<String, Object> parameters) {
        var query = em.createQuery(jpql);
        parameters.forEach(query::setParameter);
        return query.executeUpdate();
    }

    /** 탈퇴는 이미 끝났으므로 파일을 지우지 못해도 요청을 실패로 만들지 않는다. */
    private void deleteFilesAfterCommit(Long userId, List<String> files) {
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                for (String key : files) {
                    try {
                        images.delete(key);
                    } catch (RuntimeException e) {
                        log.warn("탈퇴한 회원의 이미지 파일 삭제 실패. userId: {}, 원인: {}", userId, e.getClass().getSimpleName());
                    }
                }
            }
        });
    }
}
