import 'dart:async';
import 'dart:convert';
import 'dart:io';

import 'package:dio/dio.dart' hide Response;
import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:get/get.dart';
import 'package:honbop_mate/chatting/service/chat_service.dart';
import 'package:honbop_mate/community/controller/post_controller.dart';
import 'package:honbop_mate/community/controller/post_detail_controller.dart';
import 'package:honbop_mate/community/services/gongu_service.dart';
import 'package:honbop_mate/community/views/post_detail_screen.dart';
import 'package:honbop_mate/core/services/token_service.dart';
import 'package:honbop_mate/routes/app_routes.dart';

const joinPath = '/group-buy/1/join';
const chatPath = '/chat/room/group-buy/1';
const joinedMessage = '참여 신청이 완료되었습니다.';
const alreadyJoinedMessage = '이미 참여 중인 공동구매입니다.';
const fullMessage = '모집 인원이 마감되었습니다.';
const ownPostMessage = '본인이 작성한 글에는 참여할 수 없습니다.';
const unknownResultMessage = '참여 결과를 확인하지 못했습니다. 잠시 후 다시 시도해주세요.';

/// 서버만 가짜로 바꾸고 요청 횟수를 센다. 응답 형식은 백엔드와 같다
/// (성공은 text/plain 문장, 오류는 {success, code, message, traceId} JSON).
class FakeServer implements HttpClientAdapter {
  final Map<String, int> posts = {};
  FutureOr<ResponseBody> Function() onJoin = () => text(200, joinedMessage);
  FutureOr<ResponseBody> Function() onChat = () => json(200, 10);

  FutureOr<ResponseBody> Function() onDetail = () => json(200, {
    'postId': 1,
    'title': '삼겹살 공구',
    'imageUrls': <String>[],
    'currentParticipants': 1,
    'maxParticipants': 2,
  });

  int get joinCount => posts[joinPath] ?? 0;
  int get chatCount => posts[chatPath] ?? 0;

  static ResponseBody text(int status, String body) => ResponseBody.fromString(
    body,
    status,
    headers: {
      Headers.contentTypeHeader: ['text/plain;charset=UTF-8'],
    },
  );

  static ResponseBody json(int status, Object body) => ResponseBody.fromString(
    jsonEncode(body),
    status,
    headers: {
      Headers.contentTypeHeader: [Headers.jsonContentType],
    },
  );

  static ResponseBody error(int status, String code, String message) => json(
    status,
    {'success': false, 'code': code, 'message': message, 'traceId': 'test'},
  );

  @override
  Future<ResponseBody> fetch(
    RequestOptions options,
    Stream<Uint8List>? requestStream,
    Future<void>? cancelFuture,
  ) async {
    if (options.method == 'POST') {
      posts[options.path] = (posts[options.path] ?? 0) + 1;
    }
    return switch (options.path) {
      joinPath => await onJoin(),
      chatPath => await onChat(),
      '/group-buy' => json(200, 1),
      '/group-buy/1/favorite' => text(200, '찜하기 완료'),
      '/group-buy/1' => await onDetail(),
      _ => throw StateError('예상하지 못한 요청: ${options.path}'),
    };
  }

  @override
  void close({bool force = false}) {}
}

class FakeTokenService extends GetxService implements TokenService {
  @override
  String? getAccessToken() => null;

  @override
  dynamic noSuchMethod(Invocation invocation) => super.noSuchMethod(invocation);
}

class FakeChatService extends GetxService implements ChatService {
  @override
  dynamic noSuchMethod(Invocation invocation) => super.noSuchMethod(invocation);
}

void main() {
  late FakeServer server;

  setUp(() {
    // submitPost 가 읽는 GetStorage 가 임시 폴더를 쓰게 한다.
    final storageDir = Directory.systemTemp.createTempSync('group_buy_join');
    addTearDown(() {
      try {
        storageDir.deleteSync(recursive: true);
      } on FileSystemException {
        // GetStorage 가 파일을 잡고 있으면 OS 임시 폴더 정리에 맡긴다.
      }
    });
    TestWidgetsFlutterBinding.ensureInitialized().defaultBinaryMessenger
        .setMockMethodCallHandler(
          const MethodChannel('plugins.flutter.io/path_provider'),
          (_) async => storageDir.path,
        );

    server = FakeServer();
    Get.put<Dio>(
      Dio(BaseOptions(baseUrl: 'http://server.test/api'))
        ..httpClientAdapter = server,
    );
    Get.put<TokenService>(FakeTokenService());
    Get.put<ChatService>(FakeChatService());
    Get.put<GonguService>(GonguService());
  });

  tearDown(Get.reset);

  /// 상세 화면의 로딩 표시는 계속 돌기 때문에 pumpAndSettle 대신 시간을 흘려보낸다.
  Future<void> advance(WidgetTester tester, [int milliseconds = 1000]) async {
    for (var elapsed = 0; elapsed < milliseconds; elapsed += 100) {
      await tester.pump(const Duration(milliseconds: 100));
    }
  }

  Future<void> openDetail(WidgetTester tester) async {
    await tester.pumpWidget(
      GetMaterialApp(
        home: const SizedBox(),
        getPages: [
          GetPage(
            name: AppRoutes.POST_DETAIL,
            page: () => PostDetailScreen(),
            binding: BindingsBuilder(
              () => Get.put<PostDetailController>(PostDetailController()),
            ),
          ),
        ],
      ),
    );
    unawaited(Get.toNamed('/post-detail/1'));
    await advance(tester);
  }

  final joinButton = find.text('이 공구 참여하기');
  final confirmButton = find.text('참여');
  final dialog = find.byType(AlertDialog);

  Future<void> joinOnce(WidgetTester tester) async {
    await tester.tap(joinButton);
    await advance(tester);
    await tester.tap(confirmButton);
    await advance(tester);
  }

  /// 스낵바가 사라질 때까지 기다린다.
  Future<void> dismissSnackbars(WidgetTester tester) => advance(tester, 10000);

  testWidgets('참여 버튼 한 번에 참여 요청과 채팅방 입장은 한 번씩이다', (tester) async {
    await openDetail(tester);

    // 같은 조건으로 5회 반복해 누를 때마다 요청이 정확히 1건씩 느는지 본다.
    for (var round = 1; round <= 5; round++) {
      await joinOnce(tester);

      expect(server.joinCount, round, reason: '참여 요청 횟수');
      expect(server.chatCount, round, reason: '채팅방 입장 횟수');
      expect(find.text(joinedMessage), findsOneWidget);
      await dismissSnackbars(tester);
    }
  });

  testWidgets('정원 마감으로 거절되면 채팅방에 들어가지 않고 이유를 알린다', (tester) async {
    server.onJoin = () => FakeServer.error(400, 'GROUP_BUY_FULL', fullMessage);
    await openDetail(tester);

    await joinOnce(tester);

    expect(server.joinCount, 1);
    expect(server.chatCount, 0);
    expect(find.text(fullMessage), findsOneWidget);
    await dismissSnackbars(tester);
  });

  // 이전 서버는 거절도 200 text/plain 문장으로 답한다.
  final notJoinedResponses =
      <String, (FutureOr<ResponseBody> Function(), String)>{
        '이전 서버의 정원 마감': (() => FakeServer.text(200, fullMessage), fullMessage),
        '이전 서버의 본인 글 거절': (
          () => FakeServer.text(200, ownPostMessage),
          ownPostMessage,
        ),
        '새 서버의 본인 글 거절': (
          () => FakeServer.error(400, 'GROUP_BUY_OWN_POST', ownPostMessage),
          ownPostMessage,
        ),
        '모르는 문장': (
          () => FakeServer.text(200, '<html>점검 중</html>'),
          unknownResultMessage,
        ),
        '빈 본문': (() => FakeServer.text(200, ''), unknownResultMessage),
        '문장이 아닌 본문': (() => FakeServer.json(200, true), unknownResultMessage),
      };
  notJoinedResponses.forEach((name, expected) {
    final (response, message) = expected;
    testWidgets('$name 응답이면 채팅방에 들어가지 않고 알린다', (tester) async {
      server.onJoin = response;
      await openDetail(tester);

      await joinOnce(tester);

      expect(server.joinCount, 1, reason: '참여 요청 횟수');
      expect(server.chatCount, 0, reason: '채팅방 입장 횟수');
      expect(find.text(message), findsOneWidget);
      await dismissSnackbars(tester);
    });
  });

  testWidgets('이미 참여 중이라는 응답이면 채팅방에 들어간다', (tester) async {
    server.onJoin = () => FakeServer.text(200, alreadyJoinedMessage);
    await openDetail(tester);

    await joinOnce(tester);

    expect(server.joinCount, 1);
    expect(server.chatCount, 1);
    expect(find.text(alreadyJoinedMessage), findsOneWidget);
    await dismissSnackbars(tester);
  });

  testWidgets('상세 조회가 끝나기 전에는 눌러도 아무 일이 없고 끝나면 참여된다', (tester) async {
    final detail = Completer<ResponseBody>();
    final loaded = server.onDetail;
    server.onDetail = () => detail.future;
    await openDetail(tester);

    await tester.tap(joinButton);
    await advance(tester);
    expect(tester.takeException(), isNull, reason: '참여 버튼');
    await tester.tap(find.byIcon(Icons.favorite_border));
    await advance(tester);
    expect(tester.takeException(), isNull, reason: '찜 버튼');
    expect(dialog, findsNothing);
    expect(server.posts, isEmpty);

    server.onDetail = loaded;
    detail.complete(loaded());
    await advance(tester);
    await joinOnce(tester);
    expect(server.joinCount, 1);
    expect(server.chatCount, 1);
    await dismissSnackbars(tester);
  });

  final failedDetails = <String, FutureOr<ResponseBody> Function()>{
    '서버 오류': () =>
        FakeServer.error(500, 'INTERNAL_SERVER_ERROR', '서버 내부 오류가 발생했습니다.'),
    '연결 실패': () => throw const SocketException('연결 실패'),
    '상세 정보가 아닌 응답': () => FakeServer.text(200, '<html>점검 중</html>'),
  };
  failedDetails.forEach((name, response) {
    testWidgets('상세 조회 실패($name) 후 버튼을 눌러도 오류나 요청이 없다', (tester) async {
      server.onDetail = response;
      await openDetail(tester);
      expect(tester.takeException(), isNull, reason: '실패 화면 표시');

      await tester.tap(joinButton);
      await advance(tester);
      expect(tester.takeException(), isNull, reason: '참여 버튼');
      await tester.tap(find.byIcon(Icons.favorite_border));
      await advance(tester);
      expect(tester.takeException(), isNull, reason: '찜 버튼');

      expect(dialog, findsNothing);
      expect(server.posts, isEmpty);
    });
  });

  testWidgets('서버에 연결하지 못하면 채팅방에 들어가지 않는다', (tester) async {
    server.onJoin = () => throw const SocketException('연결 실패');
    await openDetail(tester);

    await joinOnce(tester);

    expect(server.joinCount, 1);
    expect(server.chatCount, 0);
    expect(find.text('참여 신청에 실패했습니다. 잠시 후 다시 시도해주세요.'), findsOneWidget);
    await dismissSnackbars(tester);
  });

  testWidgets('버튼을 연달아 눌러도 참여 요청은 한 번이다', (tester) async {
    final response = Completer<ResponseBody>();
    server.onJoin = () => response.future;
    await openDetail(tester);

    // 같은 프레임의 두 번째 탭은 Navigator 가 흡수해 버튼에 닿지 않으므로 콜백을 직접 두 번 부른다.
    final onJoinPressed = tester
        .widget<ElevatedButton>(find.byType(ElevatedButton))
        .onPressed!;
    onJoinPressed();
    onJoinPressed();
    await advance(tester);
    expect(dialog, findsOneWidget);

    final onConfirmPressed = tester
        .widget<TextButton>(
          find.ancestor(of: confirmButton, matching: find.byType(TextButton)),
        )
        .onPressed!;
    onConfirmPressed();
    onConfirmPressed();
    await advance(tester);
    expect(server.joinCount, 1);
    expect(find.byType(PostDetailScreen), findsOneWidget);

    // 응답을 기다리는 동안 다시 눌러도 새 확인창이 뜨지 않는다
    await tester.tap(joinButton);
    await advance(tester);
    expect(dialog, findsNothing);

    response.complete(FakeServer.text(200, joinedMessage));
    await advance(tester);
    expect(server.joinCount, 1);
    expect(server.chatCount, 1);
    await dismissSnackbars(tester);
  });

  testWidgets('확인창을 취소하면 요청하지 않고 다시 참여할 수 있다', (tester) async {
    await openDetail(tester);

    await tester.tap(joinButton);
    await advance(tester);
    await tester.tap(find.text('취소'));
    await advance(tester);
    expect(server.joinCount, 0);
    expect(server.chatCount, 0);

    await joinOnce(tester);
    expect(server.joinCount, 1);
    expect(server.chatCount, 1);
    await dismissSnackbars(tester);
  });

  testWidgets('다른 알림이 떠 있어도 확인하면 확인창이 닫히고 참여된다', (tester) async {
    await openDetail(tester);
    await tester.tap(joinButton);
    await advance(tester);
    Get.snackbar('알림', '찜 목록에 추가!', snackPosition: SnackPosition.BOTTOM);
    await advance(tester, 300);

    await tester.tap(confirmButton);
    await advance(tester);

    expect(dialog, findsNothing);
    expect(server.joinCount, 1);
    expect(server.chatCount, 1);
    await dismissSnackbars(tester);
  });

  testWidgets('참여 후 채팅방 입장만 실패하면 다시 눌러 들어갈 수 있다', (tester) async {
    server.onChat = () =>
        FakeServer.error(500, 'INTERNAL_SERVER_ERROR', '서버 내부 오류가 발생했습니다.');
    await openDetail(tester);

    await joinOnce(tester);
    expect(
      find.text('참여는 완료됐지만 채팅방에 들어가지 못했습니다. 참여하기를 다시 눌러주세요.'),
      findsOneWidget,
    );
    await dismissSnackbars(tester);

    server.onJoin = () => FakeServer.text(200, alreadyJoinedMessage);
    server.onChat = () => FakeServer.json(200, 10);
    await joinOnce(tester);
    expect(find.text(alreadyJoinedMessage), findsOneWidget);
    expect(server.chatCount, 2);
    await dismissSnackbars(tester);
  });

  testWidgets('작성자가 글을 올리면 참여 요청 없이 채팅방만 만든다', (tester) async {
    await tester.pumpWidget(
      GetMaterialApp(
        home: const SizedBox(),
        getPages: [
          GetPage(name: AppRoutes.COMMUNITY, page: () => const Text('커뮤니티')),
        ],
      ),
    );
    final controller = Get.put(PostController());
    controller.titleController.text = '삼겹살 공구';
    controller.setDateRange(DateTime(2027, 1, 1), DateTime(2027, 1, 10));

    unawaited(controller.submitPost());
    await advance(tester);

    expect(server.posts, {'/group-buy': 1, chatPath: 1});
    expect(find.text('커뮤니티'), findsOneWidget);
    await dismissSnackbars(tester);
  });
}
