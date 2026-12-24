import 'dart:async';

import 'package:dio/dio.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:get/get.dart' hide Response;
import 'package:get_storage/get_storage.dart';
import 'package:honbop_mate/community/services/gongu_service.dart';
import 'package:honbop_mate/core/services/token_service.dart';
import 'package:honbop_mate/login/service/auth_api_client.dart';

import '../../support/fake_server.dart';

const refresh = '/v1/auth/refresh-token';
const signedIn = {'jwt_token': 'old', 'refresh_token': 'refresh', 'userId': 7};

late FakeServer server;
late int expired;

Future<void> start({Map<String, Object> stored = signedIn}) async {
  server = await startApp(stored: stored);
  expired = 0;
  Get.put(TokenService(Get.find<Dio>())).onSessionExpired = () => expired++;
  Get.put(AuthApiClient());
  // 새 토큰으로만 열리는 화면
  server.onRequest('/fridge/items', (request) async {
    final ok = request.headers['Authorization'] == 'Bearer new';
    return FakeServer.reply(ok ? 200 : 401, ok ? [] : {'message': '로그인이 필요합니다.'});
  });
}

Future<int?> openFridge() async {
  try {
    return (await Get.find<Dio>().get('/fridge/items')).statusCode;
  } on DioException catch (e) {
    return e.response?.statusCode;
  }
}

void main() {
  test('만료된 토큰은 한 번만 재발급받고 막힌 요청을 모두 다시 보낸다', () async {
    await start();
    server.on(refresh, 200, {'access_token': 'new', 'refresh_token': 'refresh', 'user_id': 9});

    expect(await Future.wait([openFridge(), openFridge(), openFridge()]), [200, 200, 200]);

    expect(server.to(refresh), hasLength(1));
    expect(GetStorage().read('userId'), 9, reason: '이전 버전이 잘못 저장한 번호도 바로잡는다');
  });

  test('서버가 재발급을 거절하면 사용자 번호까지 지우고 한 번만 알린다', () async {
    await start();
    server.on(refresh, 401, {'message': '로그인이 필요합니다.'});

    expect(await Future.wait([openFridge(), openFridge()]), [401, 401]);

    expect(GetStorage().read('jwt_token'), isNull);
    expect(GetStorage().read('refresh_token'), isNull);
    expect(GetStorage().read('userId'), isNull);
    expect(expired, 1);
  });

  for (final status in [500, 404]) {
    test('재발급이 $status이면 로그인 정보를 지우지 않는다', () async {
      await start();
      Get.put(GonguService()); // 같은 Dio에 예전 401 처리가 하나 더 걸려 있다
      server.on(refresh, status, {'message': '오류'});

      expect(await openFridge(), 401);

      expect(GetStorage().read('refresh_token'), 'refresh');
      expect(expired, 0);
    });
  }

  test('재발급을 기다리는 사이 로그아웃하면 로그인을 되살리지 않는다', () async {
    await start();
    final arrived = Completer<void>();
    final answer = Completer<void>();
    server.onRequest(refresh, (_) async {
      arrived.complete();
      await answer.future;
      return FakeServer.reply(200, {'access_token': 'new', 'user_id': 7});
    });

    final result = Get.find<TokenService>().renew();
    await arrived.future;
    await Get.find<TokenService>().clearTokens();
    answer.complete();

    expect(await result, RenewResult.rejected);
    expect(GetStorage().read('jwt_token'), isNull);
  });

  test('비밀번호가 틀리면 재발급하지 않고 서버의 안내를 돌려준다', () async {
    await start(stored: {});
    server.on('/v1/auth/authenticate', 401, {'error': '이메일 또는 비밀번호가 올바르지 않습니다.'});

    final response = await Get.find<AuthApiClient>().authenticate('a@example.com', 'wrong');

    expect(response.error, '이메일 또는 비밀번호가 올바르지 않습니다.');
    expect(server.to(refresh), isEmpty);
    expect(expired, 0);
  });

  test('오류 안내를 message에서도 읽고, 연결 실패는 따로 알린다', () async {
    await start(stored: {});
    final api = Get.find<AuthApiClient>();
    server.on('/v1/auth/register', 400, {'code': 'BAD_REQUEST', 'message': '동네를 찾을 수 없습니다.'});
    expect((await api.registerWithEmail({})).error, '동네를 찾을 수 없습니다.');

    server.offline = true;
    expect((await api.registerWithEmail({})).error, contains('서버에 연결하지 못했습니다'));
  });
}
