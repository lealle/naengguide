import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:get/get.dart' hide Response;
import 'package:honbop_mate/core/navigation/controllers/nav_controller.dart';
import 'package:honbop_mate/fridge/bindings/fridge_binding.dart';
import 'package:honbop_mate/fridge/views/fridge_add_step_screen.dart';
import 'package:honbop_mate/fridge/views/fridge_list_screen.dart';

import '../support/fake_server.dart';

const potato = {
  'fridgeItemId': 1,
  'itemName': '감자',
  'rawName': '감자',
  'quantity': 1,
  'unit': '개',
};

late FakeServer server;

Future<void> openFridge(WidgetTester tester) async {
  tester.view.physicalSize = const Size(1200, 2400);
  addTearDown(tester.view.reset);
  await tester.runAsync(() async => server = await startApp());
  server.on('/fridge/items', 200, []);
  Get.put(NavController());
}

Future<void> show(WidgetTester tester) async {
  await tester.pumpWidget(
    GetMaterialApp(
      initialRoute: '/fridge',
      getPages: [
        GetPage(name: '/fridge', page: () => const FridgeListScreen(), binding: FridgeBinding()),
        GetPage(name: '/fridge/add', page: () => const FridgeAddStepScreen(), binding: FridgeBinding()),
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
  testWidgets('재료 조회가 실패하면 비었다고 하지 않고, 다시 시도하면 보여 준다', (tester) async {
    await openFridge(tester);
    server.offline = true;
    await show(tester);
    expect(find.textContaining('재료를 불러오지 못했습니다'), findsOneWidget);
    expect(find.text('냉장고에 재료가 없습니다.'), findsNothing);

    server.offline = false;
    server.on('/fridge/items', 200, [potato]);
    await tester.tap(find.text('다시 시도'));
    await settle(tester);

    expect(find.text('감자'), findsOneWidget);
    expect(find.text('다시 시도'), findsNothing);
  });

  testWidgets('재료 추가가 실패하면 알리고, 다시 누르면 추가하고 목록으로 돌아간다', (tester) async {
    await openFridge(tester);
    await show(tester);
    server.on('/fridge/ingredients/resolve', 200, {'type': 'AI_PENDING', 'message': '새 재료'});
    server.on('/fridge/ingredients', 400, {'message': '수량을 확인해 주세요.'});

    await tester.tap(find.byType(FloatingActionButton));
    await settle(tester);
    await tester.enterText(find.byType(TextField), '감자');
    await tester.tap(find.byIcon(Icons.search));
    await settle(tester);
    await tester.tap(find.text('냉장고에 넣기'));
    await settle(tester);

    expect(find.text('수량을 확인해 주세요.'), findsOneWidget);
    expect(find.text('감자'), findsOneWidget, reason: '입력한 재료가 남아 있어야 한다');
    await tester.pump(const Duration(seconds: 5));
    await settle(tester);

    server.on('/fridge/ingredients', 200, potato);
    server.on('/fridge/items', 200, [potato]);
    await tester.tap(find.text('냉장고에 넣기'));
    await settle(tester);

    expect(find.byType(FridgeListScreen), findsOneWidget);
    expect(find.text('감자'), findsOneWidget);
    await tester.pump(const Duration(seconds: 5));
    await settle(tester);
  });
}
