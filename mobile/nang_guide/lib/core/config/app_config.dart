/// 앱이 접속하는 서버 주소를 한 곳에서 정한다.
///
/// 기본값 `10.0.2.2:8080` 은 Android 에뮬레이터에서 개발 PC 의 localhost:8080 이다.
/// 실기기나 다른 서버로 붙을 때는 코드를 고치지 말고 빌드 인자로 바꾼다.
///
///   flutter run --dart-define=API_HOST=<호스트>:<포트>
///   flutter build apk --dart-define=API_HOST=https://<도메인>
///
/// `https://` 를 붙이면 채팅도 `wss://` 로 접속한다. 붙이지 않으면 `http` 와 `ws` 이다.
class AppConfig {
  AppConfig._();

  static const String apiHost =
      String.fromEnvironment('API_HOST', defaultValue: '10.0.2.2:8080');

  static final ServerAddress _address = ServerAddress.parse(apiHost);

  /// `http(s)://<host>` — 끝에 `/` 없음.
  static final String serverUrl = _address.serverUrl;

  /// `http(s)://<host>/api`
  static final String apiBaseUrl = '$serverUrl/api';

  /// STOMP 웹소켓 엔드포인트.
  static final String wsUrl = _address.wsUrl;

  /// 답이 없는 서버를 기다리는 시간. 정하지 않으면 서버가 돌아와도 몇 분 동안 다시 연결하지 못한다.
  static const Duration wsConnectionTimeout = Duration(seconds: 10);
}

/// `API_HOST` 로 받은 값에서 요청 주소와 채팅 주소를 만든다.
class ServerAddress {
  const ServerAddress._(this.serverUrl, this.wsUrl);

  /// 방식을 적지 않으면 `http` 로 본다. 쓸 수 없는 값이면 [FormatException].
  factory ServerAddress.parse(String value) {
    final text = value.trim();
    final uri = Uri.parse(text.contains('://') ? text : 'http://$text');
    final secure = uri.scheme == 'https';
    if ((!secure && uri.scheme != 'http') || uri.host.isEmpty) {
      throw FormatException('API_HOST 는 <호스트>:<포트> 나 https://<도메인> 이어야 합니다.', value);
    }
    if (uri.path.replaceAll('/', '').isNotEmpty) {
      throw FormatException('API_HOST 에는 경로를 넣지 않습니다.', value);
    }
    return ServerAddress._('${uri.scheme}://${uri.authority}',
        '${secure ? 'wss' : 'ws'}://${uri.authority}/ws-stomp');
  }

  final String serverUrl;
  final String wsUrl;
}
