import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:get/get.dart' hide Response;
import 'package:honbop_mate/chatting/service/chat_service.dart';
import 'package:honbop_mate/chatting/service/stomp_service.dart';
import 'package:honbop_mate/chatting/views/chat_screen.dart';
import 'package:honbop_mate/core/services/token_service.dart';
import 'package:honbop_mate/login/service/auth_service.dart';

import '../support/fake_server.dart';

/// 소켓 대신 테스트가 연결 상태와 새 글을 정한다.
class FakeStomp extends ChatStompService {
  final sent = <String>[];
  void Function(Map<String, dynamic>)? receive;

  @override
  void enterRoom(int roomId, void Function(Map<String, dynamic>) onMessage) => receive = onMessage;

  @override
  void leaveRoom(int roomId) => receive = null;

  @override
  bool sendMessage(int roomId, int senderId, String message) {
    if (isConnected.value) sent.add(message);
    return isConnected.value;
  }
}

Map<String, dynamic> message(int id, String content, {int sender = 9}) => {
  'messageId': id,
  'senderId': sender,
  'senderNickname': '이웃',
  'content': content,
  'type': 'TEXT',
  'createdAt': '2026-12-24T10:00:00',
};

late FakeServer server;
late FakeStomp stomp;

Future<void> openRoom(WidgetTester tester, {bool offline = false}) async {
  await tester.runAsync(() async => server = await startApp(stored: {'userId': 7}));
  server.offline = offline;
  server.on('/chat/room/3', 200, {
    'messages': [message(2, '두 번째'), message(1, '첫 번째')],
  });
  Get.put(TokenService(Get.find()));
  Get.put(AuthService());
  Get.put(ChatService());
  stomp = Get.put<ChatStompService>(FakeStomp()) as FakeStomp;
  await tester.pumpWidget(GetMaterialApp(home: ChatScreen(roomId: 3, roomName: '공구방')));
  await settle(tester);
}

Future<void> settle(WidgetTester tester) async {
  for (var i = 0; i < 3; i++) {
    await tester.runAsync(() => Future<void>.delayed(const Duration(milliseconds: 20)));
    await tester.pump(const Duration(milliseconds: 300));
  }
}

void main() {
  testWidgets('상대 이름을 보여 주고, 새 글은 한 번만 더한다', (tester) async {
    await openRoom(tester);
    expect(find.text('이웃'), findsNWidgets(2));

    stomp.receive!(message(3, '세 번째'));
    stomp.receive!(message(3, '세 번째'));
    await settle(tester);

    expect(find.text('세 번째'), findsOneWidget);
  });

  testWidgets('끊겼다 다시 연결되면 그동안 온 글을 불러온다', (tester) async {
    await openRoom(tester);
    server.on('/chat/room/3', 200, {
      'messages': [message(3, '끊긴 동안 온 글'), message(2, '두 번째'), message(1, '첫 번째')],
    });

    stomp.isConnected.value = true;
    await settle(tester);

    expect(find.text('끊긴 동안 온 글'), findsOneWidget);
    expect(find.text('두 번째'), findsOneWidget);
  });

  testWidgets('연결이 끊겨 보내지 못하면 쓴 글을 지우지 않는다', (tester) async {
    await openRoom(tester);
    await tester.enterText(find.byType(TextField), '안녕하세요');

    await tester.tap(find.byIcon(Icons.send));
    await settle(tester);
    expect(find.text('보내지 못했습니다'), findsOneWidget);
    expect(find.text('안녕하세요'), findsOneWidget);
    await tester.pump(const Duration(seconds: 5));
    await settle(tester);

    stomp.isConnected.value = true;
    await tester.tap(find.byIcon(Icons.send));
    await settle(tester);
    expect(stomp.sent, ['안녕하세요']);
    expect(find.text('안녕하세요'), findsNothing);
  });

  testWidgets('지난 대화를 불러오지 못하면 다시 시도할 수 있다', (tester) async {
    await openRoom(tester, offline: true);
    expect(find.textContaining('지난 대화를 불러오지 못했습니다'), findsOneWidget);

    server.offline = false;
    await tester.tap(find.text('다시 시도'));
    await settle(tester);

    expect(find.text('첫 번째'), findsOneWidget);
  });
}
