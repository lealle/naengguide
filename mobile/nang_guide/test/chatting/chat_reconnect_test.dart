import 'dart:async';
import 'dart:io';

import 'package:flutter_test/flutter_test.dart';
import 'package:get/get.dart' hide Response;
import 'package:honbop_mate/chatting/service/stomp_service.dart';
import 'package:honbop_mate/core/services/token_service.dart';

import '../support/fake_server.dart';

/// 연결과 구독만 받아 주는 작은 STOMP 서버.
class StompServer {
  HttpServer? _http;
  final _sockets = <WebSocket>[];
  final frames = <String>[];

  Future<void> start(int port) async {
    _http = await HttpServer.bind(InternetAddress.loopbackIPv4, port, shared: true);
    _http!.listen((request) async {
      final socket = await WebSocketTransformer.upgrade(request);
      _sockets.add(socket);
      socket.listen((data) {
        final frame = '$data'.split('\n').first;
        frames.add(frame);
        if (frame == 'CONNECT') {
          socket.add('CONNECTED\nversion:1.2\nheart-beat:0,0\n\n\x00');
        }
      });
    });
  }

  Future<void> kill() async {
    for (final socket in _sockets) {
      await socket.close();
    }
    _sockets.clear();
    await _http?.close(force: true);
  }
}

Future<ChatStompService> openChat({Duration timeout = const Duration(seconds: 1)}) async {
  await startApp(stored: {'accessToken': 'token'});
  HttpOverrides.global = null;
  Get.put(TokenService(Get.find()));
  final stomp = ChatStompService(url: 'ws://127.0.0.1:8099/ws-stomp', connectionTimeout: timeout);
  addTearDown(stomp.disconnect);
  return stomp;
}

Future<void> until(bool Function() done) async {
  final limit = DateTime.now().add(const Duration(seconds: 20));
  while (!done() && DateTime.now().isBefore(limit)) {
    await Future<void>.delayed(const Duration(milliseconds: 50));
  }
}

void main() {
  test('서버가 꺼졌다 켜지면 다시 연결하고 방을 다시 구독한다', () async {
    final stomp = await openChat();
    final server = StompServer();
    await server.start(8099);
    addTearDown(server.kill);

    stomp.enterRoom(1, (_) {});
    await until(() => server.frames.contains('SUBSCRIBE'));
    expect(stomp.isConnected.value, isTrue);

    await server.kill();
    await until(() => !stomp.isConnected.value);
    server.frames.clear();
    await Future<void>.delayed(const Duration(seconds: 7)); // 꺼진 동안의 재시도가 실패한다
    await server.start(8099);
    await until(() => server.frames.contains('SUBSCRIBE'));

    expect(server.frames, contains('SUBSCRIBE'));
    expect(stomp.isConnected.value, isTrue);
  }, timeout: const Timeout(Duration(seconds: 60)));

  test('답이 없는 서버를 끝없이 기다리지 않고 다시 연결한다', () async {
    final stomp = await openChat();
    final silent = await ServerSocket.bind(InternetAddress.loopbackIPv4, 8099);
    final waiting = <Socket>[];
    silent.listen(waiting.add);
    stomp.enterRoom(1, (_) {});
    await until(() => waiting.isNotEmpty);

    await silent.close();
    final server = StompServer();
    await server.start(8099);
    addTearDown(server.kill);
    addTearDown(() => waiting.forEach((socket) => socket.destroy()));
    await until(() => server.frames.contains('SUBSCRIBE'));

    expect(server.frames, contains('SUBSCRIBE'));
  }, timeout: const Timeout(Duration(seconds: 60)));
}
