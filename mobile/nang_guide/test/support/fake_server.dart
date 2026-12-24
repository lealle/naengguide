import 'dart:convert';
import 'dart:io';
import 'dart:typed_data';

import 'package:dio/dio.dart';
import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:get/get.dart' hide Response;
import 'package:get_storage/get_storage.dart';

/// 앱의 Dio에 끼우는 가짜 서버. 경로별로 답을 정하고 받은 요청을 기록한다.
class FakeServer implements HttpClientAdapter {
  final requests = <RequestOptions>[];
  final _routes = <String, Future<ResponseBody> Function(RequestOptions)>{};

  /// 켜면 모든 요청이 연결 오류로 끝난다.
  bool offline = false;

  void on(String path, int status, Object? body) {
    onRequest(path, (_) async => reply(status, body));
  }

  void onRequest(String path, Future<ResponseBody> Function(RequestOptions) handler) {
    _routes[path] = handler;
  }

  static ResponseBody reply(int status, Object? body) => ResponseBody.fromString(
    jsonEncode(body),
    status,
    headers: {
      Headers.contentTypeHeader: ['application/json'],
    },
  );

  Iterable<RequestOptions> to(String path) => requests.where((r) => r.path == path);

  @override
  Future<ResponseBody> fetch(
    RequestOptions options,
    Stream<Uint8List>? requestStream,
    Future<void>? cancelFuture,
  ) async {
    requests.add(options);
    if (offline) {
      throw DioException.connectionError(requestOptions: options, reason: 'offline');
    }
    final handler = _routes[options.path];
    return handler == null ? reply(404, {'message': '없는 경로'}) : handler(options);
  }

  @override
  void close({bool force = false}) {}
}

/// 기기 저장소와 가짜 서버를 준비한다. 저장소는 테스트마다 비운다.
Future<FakeServer> startApp({Map<String, Object> stored = const {}}) async {
  TestWidgetsFlutterBinding.ensureInitialized();
  final dir = Directory.systemTemp.createTempSync('nang_guide_test');
  TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger.setMockMethodCallHandler(
    const MethodChannel('plugins.flutter.io/path_provider'),
    (_) async => dir.path,
  );
  Get.testMode = true;
  await GetStorage.init();
  final storage = GetStorage();
  await storage.erase();
  for (final entry in stored.entries) {
    await storage.write(entry.key, entry.value);
  }

  final server = FakeServer();
  Get.put(storage);
  Get.put(Dio(BaseOptions(baseUrl: 'http://server/api'))..httpClientAdapter = server);
  addTearDown(Get.reset);
  return server;
}
