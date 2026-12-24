package com.example.project.domain.chat.service;

import java.util.Optional;

import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.example.project.domain.chat.domain.ChatRoom;
import com.example.project.domain.chat.domain.ChatRoomMember;
import com.example.project.domain.chat.dto.ChatRoomType;
import com.example.project.domain.chat.dto.MemberRole;
import com.example.project.domain.chat.repository.ChatRoomMemberRepository;
import com.example.project.domain.chat.repository.ChatRoomRepository;
import com.example.project.domain.groupbuy.domain.GroupBuyPost;
import com.example.project.domain.groupbuy.repository.GroupBuyParticipantRepository;
import com.example.project.domain.groupbuy.repository.GroupBuyPostRepository;
import com.example.project.member.domain.Users;
import com.example.project.member.repository.UsersRepository;

import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class ChatRoomService {

    private final ChatRoomRepository chatRoomRepository;
    private final ChatRoomMemberRepository chatRoomMemberRepository;
    private final UsersRepository usersRepository;
    private final GroupBuyPostRepository postRepository;
    private final GroupBuyParticipantRepository participantRepository;

    @Transactional
    public Long createPersonalChatRoom(Long userId, Long targetId) {
        // 1. 유저 정보 조회
        Users me = findUserById(userId);
        Users target = findUserById(targetId);

     // 이미 두 사람 사이에 개인 채팅방이 있는지 먼저 확인 - 팀장님 이거 제가 추가햇어여
        Optional<Long> existingRoomId = chatRoomMemberRepository.findPersonalRoomBetweenUsers(userId, targetId);
        
        // 만약 방이 이미 있다면, 새로 만들지 않고 기존 방 ID를 바로 반환
        if (existingRoomId.isPresent()) {
            return existingRoomId.get();
        }
        
        
        // 2. 채팅방 객체 생성 (방 자체 정보만!)
        ChatRoom chatRoom = ChatRoom.builder()
                .type(ChatRoomType.PERSONAL)
                .roomName(target.getNickname() + "님과의 대화") // 기본 방 이름 설정
                .build();
        chatRoomRepository.save(chatRoom);

        // 3. ChatRoomMember에 '나'와 '상대방'을 각각 저장 (이게 포인트!)
        // 나를 OWNER로 등록
        ChatRoomMember myMember = ChatRoomMember.builder()
                .user(me)
                .room(chatRoom)
                .role(MemberRole.OWNER)
                .build();
        chatRoomMemberRepository.save(myMember);

        // 상대방을 PARTICIPANT로 등록
        ChatRoomMember targetMember = ChatRoomMember.builder()
                .user(target)
                .room(chatRoom)
                .role(MemberRole.PARTICIPANT)
                .build();
        chatRoomMemberRepository.save(targetMember);

        return chatRoom.getRoomId();
    }

    /**
     * 2. 공구/나눔 전용 채팅방 생성/참가 (GROUP_BUY)
     * 게시글에서 '채팅하기'를 눌렀을 때 게시글 정보와 연동하여 생성 또는 기존 방에 참가.
     * 글 작성자와 참여가 확정된 사용자만 들어갈 수 있다.
     */
    @Transactional
    public Long createGroupBuyChatRoom(Long userId, Long postId) {
        Users user = findUserById(userId);
        // 동시 입장으로 방이나 멤버가 중복 생성되지 않게 글 행을 잠근다.
        GroupBuyPost post = postRepository.findByPostIdForUpdate(postId)
                .orElseThrow(() -> new RuntimeException("게시글을 찾을 수 없습니다."));

        // 1. 권한 확인
        boolean isAuthor = post.getUser().getUserId().equals(userId);
        if (!isAuthor && !participantRepository.existsByUserAndPost(user, post)) {
            throw new AccessDeniedException("공동구매 참여자만 채팅방에 들어갈 수 있습니다.");
        }

        // 2. 기존 방(같은 postId + GROUP_BUY 타입)을 쓰고, 없으면 새로 생성
        ChatRoom room = chatRoomRepository.findByPostPostIdAndType(postId, ChatRoomType.GROUP_BUY)
                .orElseGet(() -> chatRoomRepository.save(ChatRoom.builder()
                        .type(ChatRoomType.GROUP_BUY)
                        .post(post)
                        .roomName("[공구] " + post.getTitle())
                        .build()));

        // 3. 아직 멤버가 아닐 때만 추가
        if (!chatRoomMemberRepository.existsByRoomRoomIdAndUserUserId(room.getRoomId(), userId)) {
            saveChatRoomMember(user, room, isAuthor ? MemberRole.OWNER : MemberRole.PARTICIPANT);
        }

        return room.getRoomId();
    }

    // 방 나가기
    @Transactional
    public void leaveRoom(Long roomId, Long userId) {
        chatRoomMemberRepository.deleteByRoomRoomIdAndUserUserId(roomId, userId);
        
        // 만약 방에 남은 인원이 없다면 방 삭제 로직 추가 가능
        if (!chatRoomMemberRepository.existsByRoomRoomId(roomId)) {
            chatRoomRepository.deleteById(roomId);
        }
    }
    
    
    // 공통 로직: 사용자 조회
    private Users findUserById(Long userId) {
        return usersRepository.findByUserId(userId)
                .orElseThrow(() -> new RuntimeException("사용자를 찾을 수 없습니다."));
    }

    // 공통 로직: 멤버 등록
    private void saveChatRoomMember(Users user, ChatRoom room, MemberRole role) {
        ChatRoomMember member = ChatRoomMember.builder()
                .user(user)
                .room(room)
                .role(role)
                .build();
        chatRoomMemberRepository.save(member);
    }
}
