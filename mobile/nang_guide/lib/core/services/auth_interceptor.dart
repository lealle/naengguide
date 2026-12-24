import 'package:dio/dio.dart';
import 'package:honbop_mate/core/services/token_service.dart';

/// 요청에 로그인 토큰을 붙이고, 401이면 한 번 재발급받아 다시 보낸다.
class AuthInterceptor extends Interceptor {
  AuthInterceptor(this._dio, this._tokens);

  final Dio _dio;
  final TokenService _tokens;

  static const _retried = 'authRetried';

  /// 아직 로그인하지 않은 상태에서 부르는 요청. 여기의 401은 "비밀번호가 틀림"이지 만료가 아니다.
  static const _signInPaths = [
    '/v1/auth/authenticate',
    '/v1/auth/register',
    '/v1/auth/refresh-token',
    '/auth/google/signin',
    '/auth/google/register-complete',
  ];

  static bool _isSignIn(RequestOptions options) => _signInPaths.any(options.path.endsWith);

  static bool _canRenew(RequestOptions options) =>
      !_isSignIn(options) &&
      !options.path.endsWith('/v1/auth/logout') &&
      options.extra[_retried] != true;

  @override
  void onRequest(RequestOptions options, RequestInterceptorHandler handler) {
    final token = _tokens.getAccessToken();
    if (token != null && options.headers['Authorization'] == null && !_isSignIn(options)) {
      options.headers['Authorization'] = 'Bearer $token';
    }
    handler.next(options);
  }

  @override
  Future<void> onError(DioException err, ErrorInterceptorHandler handler) async {
    if (err.response?.statusCode != 401) return handler.next(err);

    // 401은 여기서만 처리한다. next로 넘기면 GonguService의 예전 처리가 로그인 정보를 지운다.
    final options = err.requestOptions;
    if (!_canRenew(options)) return handler.reject(err);

    // 기다리는 사이 다른 요청이 이미 재발급받았으면 그 토큰을 쓴다.
    final current = _tokens.getAccessToken();
    final alreadyRenewed =
        current != null && options.headers['Authorization'] != 'Bearer $current';
    if (!alreadyRenewed && await _tokens.renew() != RenewResult.renewed) {
      return handler.reject(err);
    }

    options.extra[_retried] = true;
    options.headers['Authorization'] = 'Bearer ${_tokens.getAccessToken()}';
    final data = options.data;
    if (data is FormData) options.data = data.clone();
    try {
      handler.resolve(await _dio.fetch(options));
    } on DioException catch (retryError) {
      handler.reject(retryError);
    }
  }
}
