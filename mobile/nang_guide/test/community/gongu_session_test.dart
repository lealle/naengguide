import 'package:dio/dio.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:get/get.dart' hide Response;
import 'package:get_storage/get_storage.dart';
import 'package:honbop_mate/community/services/gongu_service.dart';
import 'package:honbop_mate/core/services/token_service.dart';
import 'package:honbop_mate/login/service/auth_api_client.dart';

import '../support/fake_server.dart';

const refreshPath = '/v1/auth/refresh-token';
const listPath = '/group-buy';
const joinPath = '/group-buy/1/join';
const chatPath = '/chat/room/group-buy/1';
const joinedMessage = '참여 신청이 완료되었습니다.';
const signedIn = {'jwt_token': 'old', 'refresh_token': 'refresh', 'userId': 7};

late FakeServer server;
late int expired;

/// 서버가 새 토큰으로 받아들인 요청 수
late int accepted;

/// 401 처리는 공통 세션 처리 한 곳에서만 하므로 서비스 등록 순서와 상관없이 같아야 한다.
Future<GonguService> start({required bool gonguFirst}) async {
  server = await startApp(stored: signedIn);
  expired = 0;
  accepted = 0;
  Get.put(TokenService(Get.find<Dio>())).onSessionExpired = () => expired++;
  if (gonguFirst) Get.put<GonguService>(GonguService(), permanent: true);
  Get.put<AuthApiClient>(AuthApiClient(), permanent: true);
  // 타입을 적지 않으면 FutureOr<GonguService>로 따로 등록돼 서비스가 둘이 된다.
  return Get.put<GonguService>(GonguService(), permanent: true);
}

/// 새 토큰으로만 열리는 경로
void protect(String path, Object body) {
  server.onRequest(path, (request) async {
    if (request.headers['Authorization'] != 'Bearer new') {
      return FakeServer.reply(401, {'message': '로그인이 필요합니다.'});
    }
    accepted++;
    return FakeServer.reply(200, body);
  });
}

void renewWorks() => server.on(refreshPath, 200, {
  'access_token': 'new',
  'refresh_token': 'refresh',
  'user_id': 7,
});

void expectStillSignedIn() {
  expect(GetStorage().read('refresh_token'), 'refresh', reason: '로그인 유지');
  expect(GetStorage().read('userId'), 7, reason: '사용자 번호 유지');
  expect(expired, 0, reason: '로그인 만료 알림');
}

void main() {
  for (final gonguFirst in [false, true]) {
    group(gonguFirst ? '공구 서비스를 먼저 등록해도' : '공통 인증을 먼저 등록하면', () {
      for (final status in [500, 503, 404]) {
        test('재발급이 $status이면 참여만 실패하고 로그인은 유지된다', () async {
          final gongu = await start(gonguFirst: gonguFirst);
          protect(joinPath, joinedMessage);
          server.on(refreshPath, status, {'message': '오류'});

          final result = await gongu.joinGonguRoom(1);

          expect(result.joined, isFalse);
          expectStillSignedIn();
          expect(server.to(joinPath), hasLength(1));
          expect(server.to(refreshPath), hasLength(1));
        });
      }

      test('재발급 서버에 연결하지 못해도 로그인은 유지된다', () async {
        final gongu = await start(gonguFirst: gonguFirst);
        protect(listPath, []);
        server.onRequest(refreshPath, (request) async {
          throw DioException.connectionError(requestOptions: request, reason: 'offline');
        });

        expect(await gongu.getLocalGonguRooms(), isNull);

        expectStillSignedIn();
        expect(server.to(refreshPath), hasLength(1));
      });

      test('새 토큰도 거절되면 재발급과 재시도는 한 번에서 멈춘다', () async {
        final gongu = await start(gonguFirst: gonguFirst);
        renewWorks();
        // 상한이 없으면 끝나지 않으므로 다섯 번째부터는 다른 오류로 끊는다.
        server.onRequest(joinPath, (_) async {
          final looping = server.to(joinPath).length >= 5;
          return FakeServer.reply(looping ? 500 : 401, {'message': '로그인이 필요합니다.'});
        });

        final result = await gongu.joinGonguRoom(1);

        expect(result, (joined: false, message: '로그인이 필요합니다.'));
        expect(server.to(joinPath), hasLength(2), reason: '처음 1회 + 재시도 1회');
        expect(server.to(refreshPath), hasLength(1), reason: '재발급 횟수');
        expectStillSignedIn();
      });

      test('서버가 재발급을 거절하면 로그인 정보를 지우고 한 번만 알린다', () async {
        final gongu = await start(gonguFirst: gonguFirst);
        protect(listPath, []);
        server.on(refreshPath, 401, {'message': '로그인이 필요합니다.'});

        expect(await gongu.getLocalGonguRooms(), isNull);

        expect(GetStorage().read('jwt_token'), isNull);
        expect(GetStorage().read('refresh_token'), isNull);
        expect(expired, 1);
        expect(server.to(refreshPath), hasLength(1));
      });

      test('만료된 토큰으로 조회·참여·채팅방 입장을 함께 해도 재발급은 한 번이다', () async {
        final gongu = await start(gonguFirst: gonguFirst);
        renewWorks();
        protect(listPath, [
          {'postId': 1},
        ]);
        protect(joinPath, joinedMessage);
        protect(chatPath, 10);

        final (rooms, joined, _) = await (
          gongu.getLocalGonguRooms(),
          gongu.joinGonguRoom(1),
          gongu.createGonguChattingRoom(1),
        ).wait;

        expect(rooms, [
          {'postId': 1},
        ]);
        expect(joined, (joined: true, message: joinedMessage));
        expect(accepted, 3, reason: '요청마다 한 번씩만 처리');
        expect(server.to(refreshPath), hasLength(1));
      });

      test('만료된 토큰으로 글을 올리면 재발급 뒤 한 번만 등록된다', () async {
        final gongu = await start(gonguFirst: gonguFirst);
        renewWorks();
        protect(listPath, 1);

        final postId = await gongu.createGonguRoom(
          '삼겹살 공구',
          '설명',
          10000,
          '역 앞',
          1,
          DateTime(2027, 1, 1),
          DateTime(2027, 1, 10),
          37.1,
          127.1,
        );

        expect(postId, 1);
        expect(accepted, 1);
        expect(server.to(refreshPath), hasLength(1));
      });
    });
  }

  test('화면마다 공구 서비스를 등록해도 Dio 인터셉터는 늘지 않는다', () async {
    server = await startApp(stored: signedIn);
    Get.put<TokenService>(TokenService(Get.find<Dio>()), permanent: true);
    Get.put<AuthApiClient>(AuthApiClient(), permanent: true);
    final interceptors = Get.find<Dio>().interceptors;
    final before = interceptors.length;

    for (var screen = 0; screen < 3; screen++) {
      Get.put<GonguService>(GonguService(), permanent: true);
    }

    expect(interceptors, hasLength(before));
  });}
