import 'package:dio/dio.dart';

/// 서버 오류를 사용자에게 보일 문장으로 바꾼다.
/// 서버는 대부분 `message`를, 로그인·가입 응답은 `error`를 쓴다.
String serverErrorMessage(DioException e, {required String fallback}) {
  if (e.response == null) return '서버에 연결하지 못했습니다. 인터넷 연결을 확인해 주세요.';

  final data = e.response!.data;
  if (data is Map) {
    for (final key in ['message', 'error']) {
      final value = data[key];
      if (value is String && value.trim().isNotEmpty) return value;
    }
  }
  return fallback;
}

/// 서버가 실패 이유로 보낸 `code`. 없으면 null이다.
String? serverErrorCode(DioException e) {
  final data = e.response?.data;
  return data is Map ? data['code'] as String? : null;
}
