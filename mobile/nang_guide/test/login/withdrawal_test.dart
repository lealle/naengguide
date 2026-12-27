import 'package:dio/dio.dart';
import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:get/get.dart' hide Response;
import 'package:get_storage/get_storage.dart';
import 'package:honbop_mate/core/navigation/controllers/nav_controller.dart';
import 'package:honbop_mate/core/services/token_service.dart';
import 'package:honbop_mate/login/controller/auth_controller.dart';
import 'package:honbop_mate/login/service/auth_api_client.dart';
import 'package:honbop_mate/login/service/google_auth_service.dart';
import 'package:honbop_mate/routes/app_routes.dart';
import 'package:honbop_mate/setting/views/profile_screen.dart';

import '../support/fake_server.dart';

const withdraw = '/user/delete';
const signedIn = {'jwt_token': 'access', 'refresh_token': 'refresh', 'userId': 7};

class FakeGoogle extends GoogleAuthService {
  @override
  Future<void> signOut() async {}
}

late FakeServer server;

Future<void> settle(WidgetTester tester) async {
  for (var i = 0; i < 5; i++) {
    await tester.runAsync(() => Future<void>.delayed(const Duration(milliseconds: 20)));
    await tester.pump(const Duration(milliseconds: 300));
  }
}

/// 로그인한 채 프로필 화면을 열고 "회원 탈퇴"를 누른다.
Future<void> openWithdrawal(WidgetTester tester) async {
  await tester.runAsync(() async => server = await startApp(stored: signedIn));
  server.on('/v1/auth/refresh-token', 200, {'access_token': 'access', 'user_id': 7});
  server.on('/user/me', 200, {'nickname': '민지'});
  await tester.pumpWidget(
    GetMaterialApp(
      initialRoute: AppRoutes.HOME,
      initialBinding: BindingsBuilder(() {
        Get.put(TokenService(Get.find<Dio>()), permanent: true);
        Get.put(AuthApiClient(), permanent: true);
        Get.put<GoogleAuthService>(FakeGoogle(), permanent: true);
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
  Get.to(() => const ProfileScreen());
  await settle(tester);
  await tester.tap(find.text('회원 탈퇴'));
  await settle(tester);
}

void main() {
  testWidgets('취소하면 서버에 아무것도 보내지 않는다', (tester) async {
    await openWithdrawal(tester);
    expect(find.textContaining('되돌릴 수 없습니다'), findsOneWidget);

    await tester.tap(find.text('취소'));
    await settle(tester);

    expect(server.to(withdraw), isEmpty);
    expect(GetStorage().read('refresh_token'), 'refresh');
  });

  testWidgets('비밀번호가 필요 없는 계정은 확인만 하면 탈퇴하고 로그인 화면으로 간다', (tester) async {
    await openWithdrawal(tester);
    server.on(withdraw, 200, '회원 탈퇴 처리되었습니다.');

    await tester.tap(find.text('탈퇴하기'));
    await settle(tester);

    expect(find.text('로그인 화면'), findsOneWidget);
    for (final key in signedIn.keys) {
      expect(GetStorage().read(key), isNull, reason: key);
    }
  });

  testWidgets('비밀번호가 있는 계정은 비밀번호를 물어보고, 틀리면 이유를 보여 준다', (tester) async {
    await openWithdrawal(tester);
    server.on(withdraw, 400, {'code': 'PASSWORD_REQUIRED', 'message': '비밀번호를 입력해 주세요.'});
    await tester.tap(find.text('탈퇴하기'));
    await settle(tester);

    server.on(withdraw, 400, {'code': 'PASSWORD_MISMATCH', 'message': '비밀번호가 맞지 않습니다.'});
    await tester.enterText(find.byType(TextField), 'wrong');
    await tester.tap(find.text('탈퇴하기'));
    await settle(tester);
    expect(find.text('비밀번호가 맞지 않습니다.'), findsOneWidget);
    // 칸을 다시 누르거나 지우지 않고 바로 고쳐 쓸 수 있다.
    expect(tester.widget<EditableText>(find.byType(EditableText)).controller.text, isEmpty);
    expect(tester.testTextInput.hasAnyClients, isTrue);
    expect(GetStorage().read('refresh_token'), 'refresh');

    server.on(withdraw, 200, '회원 탈퇴 처리되었습니다.');
    await tester.enterText(find.byType(TextField), 'right');
    await tester.tap(find.text('탈퇴하기'));
    await settle(tester);
    expect(server.to(withdraw).last.data, {'password': 'right'});
    expect(find.text('로그인 화면'), findsOneWidget);
  });

  testWidgets('서버에 닿지 못하면 로그인을 유지하고 알려 준다', (tester) async {
    await openWithdrawal(tester);
    server.offline = true;

    await tester.tap(find.text('탈퇴하기'));
    await settle(tester);

    expect(find.textContaining('서버에 연결하지 못했습니다'), findsOneWidget);
    expect(GetStorage().read('refresh_token'), 'refresh');
  });
}
