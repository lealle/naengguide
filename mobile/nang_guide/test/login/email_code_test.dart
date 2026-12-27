import 'package:dio/dio.dart';
import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:get/get.dart' hide Response;
import 'package:honbop_mate/core/navigation/controllers/nav_controller.dart';
import 'package:honbop_mate/core/services/token_service.dart';
import 'package:honbop_mate/login/controller/auth_controller.dart';
import 'package:honbop_mate/login/service/auth_api_client.dart';
import 'package:honbop_mate/login/service/google_auth_service.dart';
import 'package:honbop_mate/login/views/email_signup_screen.dart';
import 'package:honbop_mate/routes/app_routes.dart';

import '../support/fake_server.dart';

const send = '/auth/email-request';
const verify = '/auth/email-verify';

late FakeServer server;

Future<void> settle(WidgetTester tester) async {
  for (var i = 0; i < 3; i++) {
    await tester.runAsync(() => Future<void>.delayed(const Duration(milliseconds: 20)));
    await tester.pump(const Duration(milliseconds: 300));
  }
}

/// 가입 화면을 열고 이메일을 적는다.
Future<void> openSignUp(WidgetTester tester) async {
  await tester.runAsync(() async => server = await startApp());
  await tester.pumpWidget(
    GetMaterialApp(
      initialRoute: AppRoutes.LOGIN,
      initialBinding: BindingsBuilder(() {
        Get.put(TokenService(Get.find<Dio>()), permanent: true);
        Get.put(AuthApiClient(), permanent: true);
        Get.put(GoogleAuthService(), permanent: true);
        Get.put(NavController(), permanent: true);
        Get.put(AuthController(), permanent: true);
      }),
      getPages: [GetPage(name: AppRoutes.LOGIN, page: () => const Scaffold(body: Text('로그인 화면')))],
    ),
  );
  await settle(tester);
  Get.to(() => const EmailSignUpScreen());
  await settle(tester);
  await tester.enterText(find.widgetWithText(TextFormField, '이메일'), 'owner@example.com');
}

Future<void> press(WidgetTester tester, String label) async {
  await tester.tap(find.widgetWithText(ElevatedButton, label));
  await settle(tester);
}

Future<void> enterCode(WidgetTester tester, String code) async {
  await tester.enterText(find.widgetWithText(TextFormField, '이메일 인증번호'), code);
  await press(tester, '인증 확인');
}

bool canPress(WidgetTester tester, String label) =>
    tester.widget<ElevatedButton>(find.widgetWithText(ElevatedButton, label)).onPressed != null;

void main() {
  testWidgets('인증번호를 보내지 못하면 서버가 알려 준 이유를 보여 준다', (tester) async {
    await openSignUp(tester);
    const reason = '오늘 받을 수 있는 인증번호를 모두 사용했습니다. 내일 다시 시도해 주세요.';
    server.on(send, 429, {'success': false, 'code': 'DAILY_CODE_LIMIT', 'message': reason});

    await press(tester, '인증번호 받기');

    expect(find.text(reason), findsOneWidget);
    expect(canPress(tester, '인증번호 받기'), isTrue);
  });

  testWidgets('다섯 번 틀리면 이유를 보여 주고, 남은 시간을 기다리지 않고 새 번호를 받을 수 있다', (tester) async {
    await openSignUp(tester);
    const reason = '인증번호를 5번 틀렸습니다. 새 인증번호를 받아 주세요.';
    server.on(send, 200, true);
    server.on(verify, 400, {'success': false, 'code': 'CODE_ATTEMPTS_EXCEEDED', 'message': reason});
    await press(tester, '인증번호 받기');
    expect(canPress(tester, '재전송'), isFalse);
    await tester.pump(const Duration(seconds: 5)); // 발송 안내가 사라질 때까지
    await settle(tester);

    await enterCode(tester, '123456');

    expect(find.text(reason), findsOneWidget);
    await press(tester, '재전송');
    expect(server.to(send), hasLength(2));
  });

  testWidgets('틀린 번호와 연결 실패를 구분해 알려 준다', (tester) async {
    await openSignUp(tester);
    server.on(send, 200, true);
    server.on(verify, 200, false);
    await press(tester, '인증번호 받기');
    await tester.pump(const Duration(seconds: 5));
    await settle(tester);

    await enterCode(tester, '123456');
    expect(find.text('인증번호가 일치하지 않습니다.'), findsOneWidget);
    expect(canPress(tester, '재전송'), isFalse);
    await tester.pump(const Duration(seconds: 5));
    await settle(tester);

    server.offline = true;
    await press(tester, '인증 확인');
    expect(find.text('서버에 연결하지 못했습니다. 인터넷 연결을 확인해 주세요.'), findsOneWidget);
  });
}
