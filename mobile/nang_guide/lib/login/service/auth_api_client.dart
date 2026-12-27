import 'package:get/get.dart';
import 'package:honbop_mate/core/models/authentication_response.dart';
import 'package:honbop_mate/core/services/auth_interceptor.dart';
import 'package:honbop_mate/core/services/server_error.dart';
import 'package:honbop_mate/core/services/token_service.dart';
import 'package:dio/dio.dart' as dio;

/// ---------------------------------------------
/// Google 로그인 전용 응답 모델
/// - Google OAuth 플로우에서만 사용
/// - 신규 회원 여부, 이메일, 닉네임 포함
/// ---------------------------------------------
class GoogleAuthenticationResponse {
  final String? token;
  final String? refreshToken; // Add refreshToken field
  final int? userId;
  final bool? newUser;
  final bool? onboardingSurveyCompleted; // 온보딩 설문 완료 여부
  final String? email;
  final String? nickname;
  final String? error;

  GoogleAuthenticationResponse({
    this.token,
    this.refreshToken,
    this.userId,
    this.newUser,
    this.onboardingSurveyCompleted,
    this.email,
    this.nickname,
    this.error,
  });

  factory GoogleAuthenticationResponse.fromJson(Map<String, dynamic> json) {
    return GoogleAuthenticationResponse(
      token: json['access_token'] ?? json['token'],
      refreshToken: json['refresh_token'], // Map refresh_token
      userId: json['user_id'] ?? json['userId'],
      newUser: json['newUser'],
      onboardingSurveyCompleted: json['onboarding_survey_completed'],
      email: json['email'],
      nickname: json['nickname'],
      error: json['error'],
    );
  }
}

/// 이메일 인증번호 확인 결과. 맞으면 [signupToken]이 있고 [error]가 null이다.
/// [signupToken]은 가입 요청에 `emailToken`으로 함께 보내야 한다.
/// [needsNewCode]면 여러 번 틀려 지금 번호로는 더 확인할 수 없다.
typedef EmailCodeCheck = ({String? signupToken, String? error, bool needsNewCode});

/// ---------------------------------------------
/// 인증/회원 관련 API 통신을 담당하는 Client
/// - GetX Service로 앱 전역에서 재사용
/// - Google 로그인, 이메일 인증, 회원가입 처리
/// ---------------------------------------------
class AuthApiClient extends GetxService {
  final dio.Dio _dio =
      Get.find<dio.Dio>(); // Base URL이 http://10.0.2.2:8080/api 로 설정된채로 가져와짐
  final TokenService _tokenService = Get.find<TokenService>();

  @override
  void onInit() {
    super.onInit();
    _dio.interceptors.add(AuthInterceptor(_dio, _tokenService));
  }

  /// =================================================
  /// Google OAuth 로그인 처리
  /// - idToken을 백엔드로 전달
  /// - 신규 유저 여부 및 토큰 반환
  /// =================================================
  Future<GoogleAuthenticationResponse> googleSignIn(String idToken) {
    return _postGoogle(
      '/auth/google/signin',
      {'idToken': idToken},
      fallback: '구글 로그인에 실패했습니다. 잠시 후 다시 시도해 주세요.',
    );
  }

  Future<GoogleAuthenticationResponse> _postGoogle(
    String path,
    Map<String, dynamic> data, {
    required String fallback,
  }) async {
    try {
      final response = await _dio.post(path, data: data);
      return GoogleAuthenticationResponse.fromJson(response.data);
    } on dio.DioException catch (e) {
      return GoogleAuthenticationResponse(error: serverErrorMessage(e, fallback: fallback));
    }
  }

  /// =================================================
  /// Google 로그인 후 추가 정보 입력 완료 처리
  /// - 최초 Google 로그인 시 회원가입 마무리
  /// =================================================
  Future<GoogleAuthenticationResponse> completeGoogleRegistration(
    Map<String, dynamic> registrationData,
  ) {
    return _postGoogle(
      '/auth/google/register-complete',
      registrationData,
      fallback: '가입에 실패했습니다. 잠시 후 다시 시도해 주세요.',
    );
  }

  /// =================================================
  /// 이메일 인증번호 발송 요청
  /// - 보냈으면 null, 아니면 사용자에게 보일 이유
  /// =================================================
  Future<String?> requestEmailAuthCode(String email) async {
    const fallback = '인증번호 발송에 실패했습니다. 이메일 주소를 확인하거나 잠시 후 다시 시도해주세요.';
    try {
      final response = await _dio.post(
        '/auth/email-request',
        queryParameters: {'email': email},
      );
      return response.data == true ? null : fallback;
    } on dio.DioException catch (e) {
      return serverErrorMessage(e, fallback: fallback);
    }
  }

  /// 이메일 인증번호 검증
  Future<EmailCodeCheck> verifyEmailAuthCode(String email, String code) async {
    try {
      final response = await _dio.post(
        '/auth/email-verify',
        queryParameters: {'email': email, 'code': code},
      );
      final signupToken = response.data['signupToken'] as String?;
      return (
        signupToken: signupToken,
        error: signupToken == null ? '인증번호가 일치하지 않습니다.' : null,
        needsNewCode: false,
      );
    } on dio.DioException catch (e) {
      return (
        signupToken: null,
        error: serverErrorMessage(e, fallback: '인증번호를 확인하지 못했습니다. 잠시 후 다시 시도해 주세요.'),
        needsNewCode: serverErrorCode(e) == 'CODE_ATTEMPTS_EXCEEDED',
      );
    }
  }

  /// =================================================
  /// 닉네임 중복 여부 확인
  /// - true: 중복됨
  /// - false: 사용 가능
  /// =================================================
  /// 확인하지 못했으면 null이다.
  Future<bool?> checkNickname(String nickname) async {
    try {
      final response = await _dio.get(
        '/user/check-nickname',
        queryParameters: {'nickname': nickname},
      );
      if (response.statusCode == 200 && response.data != null) {
        return response.data['isDuplicated'];
      }
      return null;
    } catch (e) {
      print('Error in checkNickname: $e');
      return null;
    }
  }

  /// =================================================
  /// 주소(시군구) 기반 지역 코드(neighborhoodId) 조회
  /// =================================================
  Future<int?> getNeighborhoodIdBySigungu(String sigungu) async {
    try {
      final response = await _dio.get(
        '/neighborhoods/search',
        queryParameters: {'query': sigungu},
      );
      if (response.statusCode == 200 &&
          response.data is List &&
          response.data.isNotEmpty) {
        return response.data[0]['neighborhoodId'];
      }
      return null;
    } on dio.DioException catch (e) {
      print('DioError in getNeighborhoodIdBySigungu: ${e.message}');
      return null;
    } catch (e) {
      print('Unexpected error in getNeighborhoodIdBySigungu: $e');
      return null;
    }
  }

  /// =================================================
  /// 이메일 기반 회원가입 처리
  /// - 성공 시 accessToken 포함 AuthenticationResponse 반환
  /// =================================================
  Future<AuthenticationResponse> registerWithEmail(Map<String, dynamic> userData) {
    return _postEmail(
      '/v1/auth/register',
      userData,
      fallback: '가입에 실패했습니다. 잠시 후 다시 시도해 주세요.',
    );
  }

  Future<AuthenticationResponse> _postEmail(
    String path,
    Map<String, dynamic> data, {
    required String fallback,
  }) async {
    try {
      final response = await _dio.post(path, data: data);
      return AuthenticationResponse.fromJson(response.data);
    } on dio.DioException catch (e) {
      return AuthenticationResponse(
        error: serverErrorMessage(e, fallback: fallback),
        code: serverErrorCode(e),
      );
    }
  }

  /// =================================================
  /// 이메일 및 비밀번호를 사용한 사용자 인증
  /// - 성공 시 accessToken 포함 AuthenticationResponse 반환
  /// =================================================
  Future<AuthenticationResponse> authenticate(String email, String password) {
    return _postEmail(
      '/v1/auth/authenticate',
      {'email': email, 'password': password},
      fallback: '로그인에 실패했습니다. 잠시 후 다시 시도해 주세요.',
    );
  }

  /// 서버에 로그아웃을 알린다. 기기의 로그인 정보는 부르는 쪽이 이미 지웠다.
  Future<void> logout(String accessToken) async {
    await _dio.post(
      '/v1/auth/logout',
      options: dio.Options(
        headers: {'Authorization': 'Bearer $accessToken'},
        sendTimeout: const Duration(seconds: 5),
        receiveTimeout: const Duration(seconds: 5),
      ),
    );
  }

  /// 은섭 1.19 추가 API 집컴 백엔드 연결안되서 테스트는 못함 ㅠㅠ
  /// =================================================
  /// 비밀번호 변경 요청
  /// 현재 비밀번호와 새 비밀번호를 백엔드에 전송
  /// =================================================
  /// Returns true if password change is successful
  Future<bool> changePassword(
    String currentPassword,
    String newPassword,
    String confirmationPassword,
  ) async {
    try {
      final response = await _dio.post(
        '/v1/auth/change-password',
        data: {
          'currentPassword': currentPassword,
          'newPassword': newPassword,
          'confirmationPassword': confirmationPassword,
        },
      );

      if (response.statusCode == 200 && response.data == true) {
        print('Password change successful.');
        return true;
      } else {
        print('Password change failed: ${response.data}');
        return false;
      }
    } on dio.DioException catch (e) {
      print(
        'DioError in changePassword: ${e.response?.statusCode} - ${e.message}',
      );
      return false;
    } catch (e) {
      print('Unexpected error in changePassword: $e');
      return false;
    }
  }

  /// =================================================
  /// 회원 탈퇴
  /// - 서버가 바로 처리하고 되돌릴 수 없다. 거절하면 DioException을 던진다
  /// - 비밀번호가 있는 계정에서 [password]를 빼면 PASSWORD_REQUIRED로 거절한다
  /// =================================================
  Future<void> withdraw({String? password}) async {
    await _dio.post('/user/delete', data: password == null ? null : {'password': password});
  }

  /// =================================================
  /// 온보딩 설문 완료
  /// - 백엔드에 온보딩 설문이 완료되었음을 알림
  /// =================================================
  Future<bool> completeOnboardingSurvey() async {
    try {
      final response = await _dio.post('/user/onboarding/complete');
      return response.statusCode == 200;
    } catch (e) {
      print('Error in completeOnboardingSurvey: $e');
      return false;
    }
  }
}
