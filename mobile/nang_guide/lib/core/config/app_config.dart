/// 앱이 접속하는 서버 주소를 한 곳에서 정한다.
///
/// 기본값 `10.0.2.2:8080` 은 Android 에뮬레이터에서 개발 PC 의 localhost:8080 이다.
/// 실기기나 다른 서버로 붙을 때는 코드를 고치지 말고 빌드 인자로 바꾼다.
///
///   flutter run --dart-define=API_HOST=<호스트>:<포트>
class AppConfig {
  AppConfig._();

  static const String apiHost =
      String.fromEnvironment('API_HOST', defaultValue: '10.0.2.2:8080');

  /// `http://<host>` — 끝에 `/` 없음.
  static const String serverUrl = 'http://$apiHost';

  /// `http://<host>/api`
  static const String apiBaseUrl = '$serverUrl/api';

  /// STOMP 웹소켓 엔드포인트.
  static const String wsUrl = 'ws://$apiHost/ws-stomp';

  /// 답이 없는 서버를 기다리는 시간. 정하지 않으면 서버가 돌아와도 몇 분 동안 다시 연결하지 못한다.
  static const Duration wsConnectionTimeout = Duration(seconds: 10);
}
