# 냉가이드 🍳

> 냉장고 재료 관리, 레시피 추천, 이웃과의 공동구매·채팅을 묶은 앱 (Flutter 앱 · Spring Boot 백엔드)

이 저장소는 팀 프로젝트가 끝난 뒤 개인 저장소로 옮겨 보안·버그를 고치고 검증해 온 코드의 공개본입니다. 커밋 메시지의 `lab-12` 같은 표시는 비공개 작업 저장소의 PR·이슈 번호입니다.

원본 기준: [백엔드](https://github.com/Tjoeun4/BackEnd/commit/f249bd409d4ce7c7847aff579f03ccefecc39095), [앱](https://github.com/Tjoeun4/FrontEnd/commit/b369aefb49f7373452836584a23f8249a4c2f6ad)

## 대표 사례

테스트 경로는 `backend/Refrigerator/src/test/java/com/example/project/` 아래입니다.

| 문제 | 결과 | 테스트 |
| --- | --- | --- |
| 채팅방 멤버가 아니어도 대화를 볼 수 있음 | 연결, 구독, 전송, 이력 조회마다 로그인과 방 멤버 여부를 확인 | [`WebSocketConfigTest`](backend/Refrigerator/src/test/java/com/example/project/global/config/WebSocketConfigTest.java) · [`ChatServiceTest`](backend/Refrigerator/src/test/java/com/example/project/domain/chat/service/ChatServiceTest.java) |
| 공동구매 마지막 한 자리에 동시에 신청 | 한 명만 참여되고 인원 수가 맞음. 같은 사람의 중복 신청은 한 번만 저장 | [`GroupBuyJoinIntegrationTest`](backend/Refrigerator/src/test/java/com/example/project/domain/groupbuy/GroupBuyJoinIntegrationTest.java) |
| 로그아웃하거나 비밀번호를 바꿔도 이전 로그인이 유지됨 | 기기별로 로그인을 끊음. 비밀번호를 바꾸면 다른 기기도 로그아웃 | [`RefreshTokenRevokeTest`](backend/Refrigerator/src/test/java/com/example/project/security/auth/RefreshTokenRevokeTest.java) |

채팅 권한은 이렇게 나뉩니다.

| 사용자 | 구독 | 메시지 저장 | 이력 조회 |
| --- | --- | --- | --- |
| 방 멤버 | 가능 | 가능 | 가능 |
| 로그인했지만 멤버가 아님 | 거부 | 거부 | 거부(403) |
| 비로그인 | 거부 | 거부 | 거부 |

**검증:** 서버 테스트 224개, 앱 테스트 75개 통과(2026-12-28).
**아직 확인하지 않은 것:** 테스트 DB는 H2입니다. 실제 Oracle과 운영 환경, 실제 휴대폰에서는 확인하지 않았습니다.

## 기술 스택

| 영역 | 사용 기술 |
| --- | --- |
| Backend | Java 17, Spring Boot, Spring Security(JWT), Spring Data JPA, WebSocket/STOMP, Oracle |
| 앱 | Flutter |
| 외부 연동 | Gemini(레시피·영수증), Google 로그인, Firebase |

## 저장소 구조

```
backend/Refrigerator/   Spring Boot API 서버 (Gradle)
mobile/nang_guide/      Flutter 앱
```

## 로컬 실행

DB 접속 정보, JWT 키, 지도 키 같은 설정은 저장소에 넣지 않았습니다. 필요한 이름은 [`.env.example`](backend/Refrigerator/.env.example)에 있습니다.

```bash
# 백엔드 테스트 (H2, 외부 키 없이 실행)
cd backend/Refrigerator
./gradlew test

# 앱
cd mobile/nang_guide
flutter pub get
flutter run --dart-define=API_HOST=<호스트>:<포트>
```

앱의 기본 서버 주소는 Android 에뮬레이터용 `10.0.2.2:8080`입니다. `https` 서버는 `API_HOST=https://<도메인>`으로 적으며, 채팅도 `wss`로 접속합니다.
