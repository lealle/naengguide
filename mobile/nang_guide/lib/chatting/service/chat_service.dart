import 'package:get/get.dart';
import 'package:dio/dio.dart' as dio;
import 'package:stomp_dart_client/stomp_dart_client.dart';
import 'package:honbop_mate/core/config/app_config.dart';

/// ---------------------------------------------
/// 인증/회원 관련 API 통신을 담당하는 Client
/// - GetX Service로 앱 전역에서 재사용
/// - Google 로그인, 이메일 인증, 회원가입 처리
/// ---------------------------------------------
class ChatService extends GetxService {
  final dio.Dio _dio =
      Get.find<dio.Dio>(); // Base URL이 http://10.0.2.2:8080/api 로 설정된채로 가져와짐

  // ✅ 추가할 부분: 소켓 클라이언트 변수
  StompClient? _stompClient;

  // ✅ ChatController에서 부르는 그 'connect' 함수입니다.
  void connect({
    required String token,
    required Function onConnect,
    required Function(dynamic) onError,
  }) {
    _stompClient = StompClient(
      config: StompConfig(
        url: AppConfig.wsUrl,
        onConnect: (frame) {
          onConnect(); // 연결 성공 시 컨트롤러의 콜백 실행
        },
        onStompError: (frame) {
          onError(frame.body);
        },
        onWebSocketError: (err) => onError(err),
        stompConnectHeaders: {'Authorization': 'Bearer $token'},
      ),
    );
    _stompClient?.activate();
  }

  // ✅ 구독 기능을 위해 stompClient를 외부에 노출하거나 여기서 처리
  void subscribe(String destination, Function(StompFrame) callback) {
    _stompClient?.subscribe(destination: destination, callback: callback);
  }

  /// =================================================
  /// 과거 메시지 내역 로드 (방 입장 시 호출)
  /// roomId: 방 ID
  /// path : roomId
  /// 경로 : /api/chat/room/{roomId}
  /// =================================================
  Future<List<dynamic>?> fetchChatHistory(int roomId) async {
    try {
      final response = await _dio.get('/chat/room/$roomId');
      if (response.statusCode == 200) {
        final data = response.data;

        // 서버 응답 구조가 보통 아래 3개 중 하나입니다. 맞는 걸로 리턴될 거예요.
        if (data is List) return data;
        if (data is Map) {
          return data['content'] ?? data['messages'] ?? data['data'] ?? null;
        }
      }
      return null;
    } catch (e) {
      print('❌ API 요청 에러: $e');
      return null;
    }
  }

  // =============================================
  // 채팅방 관련 API -- 채팅방 조회
  // - 헤더에는 반드시 인증 토큰 포함
  // - 리퀘스트 바디 없음
  // =============================================
  Future<List<dynamic>?> fetchChatMyRooms() async {
    try {
      final response = await _dio.get('/chat/rooms');
      if (response.statusCode == 200 && response.data is List) {
        return response.data;
      }
      return null;
    } catch (e) {
      print('JSON Parsing Error: $e');
      return null;
    }
  }
}
