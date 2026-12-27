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
const register = '/v1/auth/register';

late FakeServer server;

Future<void> settle(WidgetTester tester) async {
  for (var i = 0; i < 3; i++) {
    await tester.runAsync(() => Future<void>.delayed(const Duration(milliseconds: 20)));
    await tester.pump(const Duration(milliseconds: 300));
  }
}

/// 가입 화면을 열고 이메일을 적는다.
Future<void> openSignUp(WidgetTester tester) async {
  tester.view.physicalSize = const Size(800, 2000); // 모든 칸이 한 화면에 보이게
  tester.view.devicePixelRatio = 1;
  addTearDown(tester.view.reset);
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
      getPages: [
        GetPage(name: AppRoutes.LOGIN, page: () => const Scaffold(body: Text('로그인 화면'))),
        GetPage(name: AppRoutes.HOME, page: () => const Scaffold(body: Text('홈 화면'))),
      ],
    ),
  );
  await settle(tester);
  Get.to(() => const EmailSignUpScreen());
  await settle(tester);
  await tester.enterText(find.widgetWithText(TextFormField, '이메일'), 'owner@example.com');
}

Finder field(String label) => find.widgetWithText(TextFormField, label);

/// 서버가 [ticket]을 주도록 하고 이메일을 인증한다.
Future<void> verifyEmail(WidgetTester tester, {required String sendLabel, required String ticket}) async {
  server.on(send, 200, true);
  server.on(verify, 200, {'verified': true, 'signupToken': ticket});
  await press(tester, sendLabel);
  await enterCode(tester, '123456');
}

/// 이메일 인증을 뺀 나머지 칸을 채운다.
Future<void> fillProfile(WidgetTester tester) async {
  server.on('/user/check-nickname', 200, {'isDuplicated': false});
  server.on('/neighborhoods/search', 200, [
    {'neighborhoodId': 11110},
  ]);
  await tester.enterText(field('닉네임'), '새회원');
  await press(tester, '중복체크');
  await tester.tap(find.byType(DropdownButtonFormField<String>));
  await settle(tester);
  await tester.tap(find.text('여자').last);
  await settle(tester);
  await tester.enterText(field('나이'), '30');
  await tester.enterText(field('비밀번호'), 'test-password-1');
  await tester.enterText(field('비밀번호 확인하기'), 'test-password-1');
  await tester.tap(field('주소'));
  await settle(tester);
  Get.back(result: {'sigungu': '종로구', 'zonecode': '03000', 'roadAddress': '서울 종로구 세종대로 1'}); // 주소 검색 화면에서 고른 결과
  await settle(tester);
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
    server.on(verify, 200, {'verified': false, 'signupToken': null});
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

  testWidgets('이메일을 인증하고 받은 확인값을 가입 요청에 함께 보낸다', (tester) async {
    await openSignUp(tester);
    server.on(register, 200, {
      'access_token': 'access',
      'refresh_token': 'refresh',
      'user_id': 7,
      'onboarding_survey_completed': true,
    });
    await verifyEmail(tester, sendLabel: '인증번호 받기', ticket: 'ticket-1');
    await fillProfile(tester);

    await press(tester, '회원가입');

    expect(server.to(register).single.data, containsPair('emailToken', 'ticket-1'));
    expect(find.text('홈 화면'), findsOneWidget);
  });

  testWidgets('확인값이 만료됐으면 적은 내용을 그대로 두고 이메일만 다시 인증하게 한다', (tester) async {
    await openSignUp(tester);
    const reason = '이메일 인증을 다시 해 주세요.';
    server.on(register, 400, {'error': reason, 'code': 'EMAIL_NOT_VERIFIED'});
    await verifyEmail(tester, sendLabel: '인증번호 받기', ticket: 'old');
    await fillProfile(tester);
    for (var i = 0; i < 3; i++) {
      // 알림은 한 번에 하나씩 뜬다. 앞선 알림(발송, 인증, 닉네임)이 모두 사라질 때까지
      await tester.pump(const Duration(seconds: 5));
      await settle(tester);
    }

    await press(tester, '회원가입');

    expect(find.text(reason), findsOneWidget);
    expect(canPress(tester, '회원가입'), isFalse);
    await verifyEmail(tester, sendLabel: '재전송', ticket: 'new');
    await press(tester, '회원가입');
    final last = server.to(register).last.data as Map;
    expect(last, containsPair('emailToken', 'new'));
    expect(last, containsPair('nickname', '새회원'));
  });

  testWidgets('다른 이유로 가입하지 못하면 이메일을 다시 인증하지 않고 가입할 수 있다', (tester) async {
    await openSignUp(tester);
    server.on(register, 409, {'error': '이미 가입된 이메일 주소입니다. 로그인을 시도해 주세요.'});
    await verifyEmail(tester, sendLabel: '인증번호 받기', ticket: 'ticket-1');
    await fillProfile(tester);

    await press(tester, '회원가입');

    expect(canPress(tester, '회원가입'), isTrue);
    expect(canPress(tester, '인증 확인'), isFalse);
  });
}
