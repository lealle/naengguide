// 백엔드 채팅과 연결할 수 있는 STOMP 서비스
import 'dart:convert';

import 'package:get/get.dart';
import 'package:honbop_mate/core/services/token_service.dart';
import 'package:stomp_dart_client/stomp_dart_client.dart';
import 'package:honbop_mate/core/config/app_config.dart';

class ChatStompService extends GetxService {
  // GetxService 상속 추천
  ChatStompService({String? url, this.connectionTimeout = AppConfig.wsConnectionTimeout})
    : _url = url ?? AppConfig.wsUrl;

  final String _url;
  final Duration connectionTimeout;
  StompClient? _client;

  /// 지금 열어 둔 방과 새 글을 받을 함수. 연결이 끊겼다 돌아오면 다시 구독한다.
  final _rooms = <int, void Function(Map<String, dynamic>)>{};
  final _subscriptions = <int, StompUnsubscribe>{};

  var isConnected = false.obs;

  Future<void> connect() async {
    // 1. 이미 연결되어 있다면 중복 방지 (안전하게 ?. 사용)
    if (_client != null && _client!.isActive) return; // 연결됐거나 다시 연결하는 중이다.

    final tokens = Get.find<TokenService>();
    final headers = <String, String>{};

    print("📡 [소켓 시도] 주소: $_url");

    // 2. _client가 late가 아니므로 이제 안전하게 새로 할당 가능합니다.
    _client = StompClient(
      config: StompConfig(
        url: _url,
        connectionTimeout: connectionTimeout,
        onConnect: (frame) {
          _subscriptions.clear();
          _rooms.keys.forEach(_subscribe);
          isConnected.value = true;
        },
        // 끊겨서 다시 연결할 때도 그때의 토큰을 쓴다.
        beforeConnect: () async =>
            headers['Authorization'] = 'Bearer ${tokens.getAccessToken()}',
        stompConnectHeaders: headers,
        onWebSocketDone: () => isConnected.value = false,
        onWebSocketError: (error) => print("❌ 웹소켓 에러: $error"),
        onStompError: (frame) => print("❌ STOMP 에러: ${frame.body}"),
        onDisconnect: (frame) {
          isConnected.value = false;
          print("🔌 소켓 연결 종료");
        },
      ),
    );

    _client!.activate();
  }

  void enterRoom(int roomId, void Function(Map<String, dynamic>) onMessage) {
    _rooms[roomId] = onMessage;
    if (_client?.connected ?? false) _subscribe(roomId);
    connect();
  }

  void leaveRoom(int roomId) {
    _rooms.remove(roomId);
    final unsubscribe = _subscriptions.remove(roomId);
    if (_client?.connected ?? false) unsubscribe?.call();
  }

  void _subscribe(int roomId) {
    if (_subscriptions.containsKey(roomId)) return;
    _subscriptions[roomId] = _client!.subscribe(
      destination: '/sub/chat/room/$roomId',
      callback: (frame) {
        if (frame.body != null) _rooms[roomId]?.call(json.decode(frame.body!));
      },
    );
  }

  /// 서버로 보냈으면 true. 연결이 끊겨 있으면 보내지 않고 false를 준다.
  bool sendMessage(int roomId, int senderId, String message) {
    final client = _client;
    if (client == null || !client.connected) return false;
    client.send(
      destination: '/pub/chat/message',
      body: jsonEncode({
        'roomId': roomId,
        'senderId': senderId,
        'content': message,
        'type': 'TEXT',
      }),
    );
    return true;
  }

  /// 로그아웃할 때 부른다. 남기면 다음 사용자의 메시지가 이전 사용자 이름으로 전송된다.
  void disconnect() {
    _rooms.clear();
    _subscriptions.clear();
    _client?.deactivate();
    _client = null;
    isConnected.value = false;
  }

  @override
  void onClose() {
    disconnect();
    super.onClose();
  }
}
