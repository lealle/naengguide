import 'package:dio/dio.dart';
import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:get/get.dart' hide Response;
import 'package:get_storage/get_storage.dart';
import 'package:honbop_mate/core/navigation/controllers/nav_controller.dart';
import 'package:honbop_mate/core/services/token_service.dart';
import 'package:honbop_mate/core/views/splash_screen.dart';
import 'package:honbop_mate/login/controller/auth_controller.dart';
import 'package:honbop_mate/login/service/auth_api_client.dart';
import 'package:honbop_mate/login/service/google_auth_service.dart';
import 'package:honbop_mate/routes/app_routes.dart';

import '../support/fake_server.dart';

const refresh = '/v1/auth/refresh-token';
const signedIn = {'jwt_token': 'old', 'refresh_token': 'refresh', 'userId': 7};

class FakeGoogle extends GoogleAuthService {
  @override
  Future<void> signOut() async => throw Exception('구글 로그아웃 실패');
}

late FakeServer server;

Future<void> openApp(WidgetTester tester, {Map<String, Object> stored = const {}, bool offline = false}) async {
  await tester.runAsync(() async => server = await startApp(stored: stored));
  server.offline = offline;
  await tester.pumpWidget(
    GetMaterialApp(
      initialRoute: AppRoutes.SPLASH,
      initialBinding: BindingsBuilder(() {
        Get.put(TokenService(Get.find<Dio>()), permanent: true);
        Get.put(AuthApiClient(), permanent: true);
        Get.put<GoogleAuthService>(FakeGoogle(), permanent: true);
        Get.put(NavController(), permanent: true);
        Get.put(AuthController(), permanent: true);
      }),
      getPages: [
        GetPage(name: AppRoutes.SPLASH, page: () => const SplashScreen()),
        for (final route in [AppRoutes.LOGIN, AppRoutes.HOME, AppRoutes.PANTRY_ONBOARDING])
          GetPage(name: route, page: () => Scaffold(body: Text('화면 $route'))),
      ],
    ),
  );
  await settle(tester);
}

Future<void> settle(WidgetTester tester) async {
  for (var i = 0; i < 5; i++) {
    await tester.runAsync(() => Future<void>.delayed(const Duration(milliseconds: 20)));
    await tester.pump(const Duration(milliseconds: 300));
  }
}

void main() {
  testWidgets('처음 켜면 로그인 화면으로 간다', (tester) async {
    await openApp(tester);
    expect(find.text('화면 ${AppRoutes.LOGIN}'), findsOneWidget);
  });

  testWidgets('서버가 끊겨 있으면 로그인을 유지하고, 다시 시도하면 홈으로 간다', (tester) async {
    await openApp(tester, stored: signedIn, offline: true);
    expect(find.textContaining('서버에 연결하지 못했습니다'), findsOneWidget);
    expect(GetStorage().read('refresh_token'), 'refresh');

    server.offline = false;
    server.on(refresh, 200, {'access_token': 'new', 'user_id': 7});
    await tester.tap(find.text('다시 시도'));
    await settle(tester);

    expect(find.text('화면 ${AppRoutes.HOME}'), findsOneWidget);
  });

  testWidgets('서버에 닿지 못하고 구글 로그아웃이 실패해도 로그아웃된다', (tester) async {
    await openApp(tester, stored: signedIn, offline: true);

    await tester.runAsync(() => Get.find<AuthController>().logout());
    await settle(tester);

    expect(find.text('화면 ${AppRoutes.LOGIN}'), findsOneWidget);
    for (final key in signedIn.keys) {
      expect(GetStorage().read(key), isNull, reason: key);
    }
  });

  testWidgets('로그아웃은 지우기 전의 토큰으로 서버에 알린다', (tester) async {
    await openApp(tester, stored: signedIn);
    server.on('/v1/auth/logout', 200, null);

    await tester.runAsync(() => Get.find<AuthController>().logout());
    await settle(tester);

    expect(server.to('/v1/auth/logout').single.headers['Authorization'], 'Bearer old');
  });

  testWidgets('로그인하면 받은 사용자 번호를 저장하고, 번호가 없으면 이전 번호를 남기지 않는다', (tester) async {
    await openApp(tester);
    await tester.runAsync(() => GetStorage().write('userId', 1));
    final auth = Get.find<AuthController>();
    const response = {'access_token': 'a', 'refresh_token': 'r', 'onboarding_survey_completed': true};

    server.on('/v1/auth/authenticate', 200, {...response, 'user_id': 42});
    await tester.runAsync(() => auth.signInWithEmail('a@example.com', 'pw'));
    expect(GetStorage().read('userId'), 42);

    server.on('/v1/auth/authenticate', 200, response);
    await tester.runAsync(() => auth.signInWithEmail('b@example.com', 'pw'));
    expect(GetStorage().read('userId'), isNull);
  });
}
