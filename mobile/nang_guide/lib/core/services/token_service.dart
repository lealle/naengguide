import 'dart:convert';

import 'package:dio/dio.dart';
import 'package:get/get.dart' hide Response;
import 'package:get_storage/get_storage.dart';
import 'package:honbop_mate/core/models/authentication_response.dart';

enum RenewResult {
  /// 새 토큰을 받았다.
  renewed,

  /// 서버가 로그인을 거절했다. 다시 로그인해야 한다.
  rejected,

  /// 서버에 닿지 못했거나 서버 오류다. 로그인 정보는 그대로 둔다.
  unreachable,
}

/// 로그인 정보(토큰, 사용자 번호)를 기기에 저장하고 재발급하는 서비스
class TokenService extends GetxService {
  TokenService(this._dio);

  final GetStorage _storage = Get.find<GetStorage>();
  final Dio _dio;

  static const _refreshPath = '/v1/auth/refresh-token';
  static const _userKeys = ['userId', 'neighborhood_id', 'nickname'];

  /// 서버가 재발급을 거절해 로그인 정보를 지운 뒤 한 번 부른다.
  void Function()? onSessionExpired;

  Future<RenewResult>? _renewing;

  String? getAccessToken() => _storage.read('jwt_token');

  String? getRefreshToken() => _storage.read('refresh_token');

  /// 로그인한 사람이 바뀔 수 있으므로 이전 사용자 정보는 지우고 저장한다.
  Future<void> startSession({
    required String accessToken,
    required String? refreshToken,
    required int? userId,
  }) async {
    await clearTokens();
    await saveTokens(accessToken, refreshToken);
    if (userId != null) await _storage.write('userId', userId);
  }

  Future<void> saveTokens(String accessToken, String? refreshToken) async {
    await _storage.write('jwt_token', accessToken);
    if (refreshToken != null) {
      await _storage.write('refresh_token', refreshToken);
    }
  }

  /// 토큰과 함께 사용자 번호도 지운다. 남기면 다음 사용자의 채팅에서 내 말과 상대 말이 바뀐다.
  Future<void> clearTokens() async {
    for (final key in ['jwt_token', 'refresh_token', ..._userKeys]) {
      await _storage.remove(key);
    }
  }

  /// 새 접근 토큰을 받는다. 동시에 여러 번 불러도 요청은 한 번만 보낸다.
  Future<RenewResult> renew() {
    return _renewing ??= _renew().whenComplete(() => _renewing = null);
  }

  Future<bool> refreshToken() async => await renew() == RenewResult.renewed;

  Future<RenewResult> _renew() async {
    final refreshToken = getRefreshToken();
    if (refreshToken == null) {
      return getAccessToken() == null ? RenewResult.rejected : _expire();
    }

    try {
      final response = await _dio.post(
        _refreshPath,
        options: Options(
          headers: {'Authorization': 'Bearer $refreshToken'},
          sendTimeout: const Duration(seconds: 10),
          receiveTimeout: const Duration(seconds: 10),
        ),
      );
      // 기다리는 사이 로그아웃했거나 다른 계정으로 로그인했으면 저장하지 않는다.
      if (getRefreshToken() != refreshToken) return RenewResult.rejected;

      final data = response.data is String ? jsonDecode(response.data) : response.data;
      final renewed = AuthenticationResponse.fromJson(data as Map<String, dynamic>);
      final accessToken = renewed.accessToken;
      if (accessToken == null) return RenewResult.unreachable;

      await saveTokens(accessToken, renewed.refreshToken);
      if (renewed.userId != null) await _storage.write('userId', renewed.userId);
      return RenewResult.renewed;
    } on DioException catch (e) {
      if (e.response?.statusCode != 401) return RenewResult.unreachable;
      if (getRefreshToken() != refreshToken) return RenewResult.rejected;
      return _expire();
    } on FormatException {
      return RenewResult.unreachable;
    } on TypeError {
      return RenewResult.unreachable;
    }
  }

  Future<RenewResult> _expire() async {
    await clearTokens();
    onSessionExpired?.call();
    return RenewResult.rejected;
  }
}
