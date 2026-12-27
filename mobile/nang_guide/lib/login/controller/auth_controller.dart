import 'dart:async';

import 'package:get/get.dart';
import 'package:honbop_mate/chatting/service/stomp_service.dart';
import 'package:honbop_mate/core/dialog/welcome_dialog.dart';
import 'package:honbop_mate/core/navigation/controllers/nav_controller.dart';
import 'package:honbop_mate/core/models/authentication_response.dart';
import 'package:honbop_mate/core/services/token_service.dart';
import 'package:honbop_mate/login/service/auth_api_client.dart';
import 'package:honbop_mate/login/service/google_auth_service.dart';
import 'package:honbop_mate/login/views/google_signup_screen.dart';
import 'package:honbop_mate/routes/app_routes.dart';

/// --------------------------------------------------
/// 인증 상태 및 인증 플로우를 총괄하는 GetX 컨트롤러
/// - Google 로그인 전체 흐름 제어
/// - 자동 로그인(토큰 기반) 처리
/// - 신규 / 기존 사용자 분기 처리
/// - JWT 토큰 저장 및 로그인 상태에 따른 화면 전환 · 관리
/// --------------------------------------------------
class AuthController extends GetxController {
  // GetxController는 상태 관리 + 로직처리 + 화면 전환을 담당. 이를 상속하겠다는건 GetxController 클래스의 모든 기능과 속성을 그대로 혹은 재정의해서 사용하겠다는 뜻
  /// Google OAuth 인증 처리 서비스
  late final GoogleAuthService
  _googleAuthService; // late는 나중에 초기화하겠다는 선언. 정리하면 처음 사용할 때 딱 한번만 값을 할당하고, 그 이후엔 절대 바꾸지 않겠다는 의미.
  late final AuthApiClient _authApiClient;
  late final TokenService _tokenService;

  var isLoading = false
      .obs; // .obs는 GetX의 메소드 - 해당 변수를 관찰하겠다는 뜻. 값이 바뀌면 자신(Obx) 내부에 있는 위젯만 즉시 새로고침
  var errorMessage = ''.obs;

  /// 앱을 켤 때 서버에 닿지 못했다. 첫 화면이 다시 시도 버튼을 보여 준다.
  final serverUnreachable = false.obs;

  @override
  void onInit() {
    // onInit() 메서드는 GetX 라이브러리의 컨트롤러(GetxController)가 생성될 때 가장 먼저 호출되는 초기화 메서드(플러터의 initState()와 비슷한 역할). AuthController(현재 클래스)가 메모리에 생성될 때 호출됨
    super.onInit(); // 부모 클래스(GetXController)의 기본 초기화 로직을 먼저 실행
    _googleAuthService =
        Get.find<
          GoogleAuthService
        >(); // .find 메서드는 이미 메모리에 생성되어 있는 객체(컨트롤러(여기서는 GoogleAuthService 인스턴스))를 찾아서 가져와라라는 뜻의 메서드. Get.find()는 반드시 어딘가에서 Get.put()으로 메모리에 등록이 되어있어야 사용 가능. 인스턴스를 가져왔다는 뜻은 필요할 때 해당 객체의 메서드를 호출할 수 있는 상태가 되었다는 뜻. 일반적으로 Get.put으로 등록된 인스턴스는 앱 종료시까지 살아있음
    _authApiClient = Get.find<AuthApiClient>();
    _tokenService = Get.find<TokenService>();
    _tokenService.onSessionExpired = _onSessionExpired;
  }

  @override
  void onReady() {
    // onReady() 메서드는 화면이 다 준비되었으니 이제 본격적으로 프로그램을 돌려봐!라는 신호탄 역할. UI 렌더링이 완료된 후 호출됨. (전체적인 흐름 컨트롤러 생성 -> onInit() -> UI렌더링 -> onReady())
    super.onReady();
    checkLoginStatus();
  }

  /// 저장된 로그인으로 시작한다. 서버가 거절할 때만 로그인 화면으로 보내고,
  /// 서버에 닿지 못하면 로그인 정보를 그대로 두고 다시 시도하게 한다.
  Future<void> checkLoginStatus() async {
    serverUnreachable(false);
    if (_tokenService.getRefreshToken() == null) {
      await _tokenService.clearTokens();
      Get.offAllNamed(AppRoutes.LOGIN);
      return;
    }

    switch (await _tokenService.renew()) {
      case RenewResult.renewed:
        Get.offAllNamed(AppRoutes.HOME);
      case RenewResult.unreachable:
        serverUnreachable(true);
      case RenewResult.rejected:
        break; // _onSessionExpired가 로그인 화면으로 보냈다.
    }
  }

  void _onSessionExpired() {
    _leaveSession();
    Get.snackbar('다시 로그인해 주세요', '로그인이 만료되었습니다.');
  }

  /// 로그인 화면으로 돌아가면서 이전 사용자의 채팅 연결과 화면 상태를 비운다.
  void _leaveSession() {
    if (Get.isRegistered<ChatStompService>()) {
      Get.find<ChatStompService>().disconnect();
    }
    if (Get.isRegistered<NavController>()) {
      Get.find<NavController>().changeIndex(0);
    }
    Get.offAllNamed(AppRoutes.LOGIN);
  }

  /// ==================================================
  /// Google 로그인 메인 플로우
  ///
  /// 1. Google OAuth 로그인 실행
  /// 2. idToken 획득
  /// 3. 백엔드에 idToken 전달
  /// 4. 신규/기존 유저 분기 처리
  /// ==================================================
  Future<void> signInWithGoogle() async {
    // google_auth_service.dart에 있는 함수와 이름은 같지만 다른 함수. 즉, 현재 클래스인 AuthController만의 함수
    isLoading(true); // RxBoolean 타입 변수 isLoading의 값을 true로 변경
    errorMessage(''); // errorMessage의 값을 공백으로 변경

    try {
      final googleUser = await _googleAuthService
          .signInWithGoogle(); // 실제 구글 로그인을 실행하는 함수를 사용하여 return된 googleUser 객체를 googleUser에 저장

      if (googleUser != null && googleUser.authentication != null) {
        // 로그인 팝업 취소 등으로 실패해서 googleUser가 null로 반환되지 않을 때. 즉, 구글 로그인에 성공·토큰을 가져올 수 있는 상태일 때
        final String? idToken = googleUser
            .authentication!
            .idToken; // googleUser객체의 인증정보 중 idToken을 가져와 idToken 변수에 저장(?로 null일 가능성 열어둠).

        if (idToken != null) {
          // idToken이 null이 아닐 때
          final authResponse = await _authApiClient.googleSignIn(
            idToken,
          ); // authApiClient에 있는 백엔드와 통신하여 구글 로그인을 하는 함수를 (idToken을 매개변수로 하여)호출하여 반환된 결과를 authResponse 변수에 저장
          /// -------------------------------
          /// 신규 사용자 분기
          /// - 추가 정보 입력 화면으로 이동
          /// -------------------------------
          if (authResponse.newUser == true) {
            // 백엔드에서 반환한 newUser 필드가 true이면. 즉, 신규 가입 사용자(이메일이 DB에 없는 사용자)이면
            print('Frontend: New user. Navigating to GoogleSignUpScreen.');
            Get.offAll(
              () => GoogleSignUpScreen(
                idToken: idToken, // 가입을 끝낼 때 서버가 이 토큰으로 이메일을 다시 확인한다
                // 쌓여 있는 모든 화면 지우고 구글 회원가입 위젯(간소화된 회원가입 페이지)으로 이동
                email: authResponse
                    .email!, // 백엔드에서 반환한 email 필드를 GoogleSignUpScreen 위젯에 있는 생성자의 매개변수로 전달
                displayName:
                    authResponse.nickname ??
                    '사용자', // 같은 원리로 백엔드에서 반환한 nickname 필드를 생성자의 매개변수로 전달(email과 displayName은 GoogleSignUpScreen에서 required이기 때문에 반드시 전달해야 함)
              ),
            );

            /// -------------------------------
            /// 기존 사용자 또는 가입 완료 사용자
            /// - JWT 저장 후 홈 화면 이동
            /// -------------------------------
          } else if (authResponse.token != null) {
            // newUser 필드가 false이지만, token이 있다면. 즉, 이미 가입한 사용자 혹은 회원가입을 마친 사용자
            await _tokenService.startSession(
              accessToken: authResponse.token!,
              refreshToken: authResponse.refreshToken,
              userId: authResponse.userId,
            );
            await _handleLoginSuccess(
              authResponse.onboardingSurveyCompleted ?? false,
              false,
            );
          } else {
            errorMessage(authResponse.error ?? '구글 로그인에 실패했습니다.');
          }

          /// -------------------------------
          /// 인증 실패 또는 예외 응답
          /// -------------------------------
        } else {
          errorMessage('구글 계정을 확인하지 못했습니다. 다시 시도해 주세요.');
        }
      } else {
        errorMessage('구글 로그인을 마치지 못했습니다.');
      }
    } catch (e) {
      errorMessage('구글 로그인 중 문제가 생겼습니다. 다시 시도해 주세요.');
    } finally {
      isLoading(false);
    }
  }

  /// ==================================================
  /// Google 신규 회원 가입 완료 처리
  /// - 추가 정보 입력 후 최종 회원가입
  /// - 성공 시 JWT 저장
  /// ==================================================
  Future<void> completeGoogleRegistration(
    Map<String, dynamic> registrationData,
  ) async {
    isLoading(true);
    errorMessage('');

    try {
      final authResponse = await _authApiClient.completeGoogleRegistration(
        registrationData,
      );

      if (authResponse.token != null) {
        await _tokenService.startSession(
          accessToken: authResponse.token!,
          refreshToken: authResponse.refreshToken,
          userId: authResponse.userId,
        );
        await _handleLoginSuccess(
          authResponse.onboardingSurveyCompleted ?? false,
          true,
        );
      } else {
        errorMessage(authResponse.error ?? '가입에 실패했습니다.');
      }
    } catch (e) {
      errorMessage('가입 중 문제가 생겼습니다. 다시 시도해 주세요.');
    } finally {
      isLoading(false);
    }
  }

  Future<void> _handleLoginSuccess(
    bool onboardingSurveyCompleted,
    bool isNewUser,
  ) async {
    // 1. 온보딩 완료 여부 체크
    if (onboardingSurveyCompleted) {
      // 완료된 유저는 홈으로
      print(
        'AuthController: Onboarding already completed. Navigating to Home.',
      );
      Get.offAllNamed(AppRoutes.HOME);
    } else {
      // 2. 미완료 유저는 신규 여부에 따라 웰컴 다이얼로그 후 설문 페이지로
      print(
        'AuthController: Onboarding NOT completed. Navigating to Pantry Onboarding.',
      );
      if (isNewUser) {
        await showWelcomeDialog(Get.context!);
      }
      // 강제로 설문 페이지 이동 (뒤로가기 불가)
      Get.offAllNamed(AppRoutes.PANTRY_ONBOARDING);
    }
  }

  /// ==================================================
  /// 이메일 로그인
  /// ==================================================
  Future<void> signInWithEmail(String email, String password) {
    return _signIn(() => _authApiClient.authenticate(email, password), isNewUser: false);
  }

  /// 서버의 답을 돌려준다. 답을 처리하다 문제가 생기면 null이다.
  Future<AuthenticationResponse?> _signIn(
    Future<AuthenticationResponse> Function() request, {
    required bool isNewUser,
  }) async {
    isLoading(true);
    errorMessage('');
    try {
      final response = await request();
      if (response.accessToken == null) {
        errorMessage(response.error ?? '로그인에 실패했습니다.');
        return response;
      }
      await _tokenService.startSession(
        accessToken: response.accessToken!,
        refreshToken: response.refreshToken,
        userId: response.userId,
      );
      await _handleLoginSuccess(response.onboardingSurveyCompleted ?? false, isNewUser);
      return response;
    } catch (e) {
      errorMessage('문제가 생겼습니다. 잠시 후 다시 시도해 주세요.');
      return null;
    } finally {
      isLoading(false);
    }
  }

  /// ==================================================
  /// 이메일 회원가입
  /// ==================================================
  Future<AuthenticationResponse?> registerWithEmail(Map<String, dynamic> userData) {
    return _signIn(() => _authApiClient.registerWithEmail(userData), isNewUser: true);
  }

  /// 기기의 로그인 정보를 먼저 지운다. 서버에 닿지 못해도 로그아웃된다.
  Future<void> logout() async {
    final accessToken = _tokenService.getAccessToken();
    await _tokenService.clearTokens();
    _leaveSession();

    if (accessToken != null) unawaited(_quietly(() => _authApiClient.logout(accessToken)));
    unawaited(_quietly(_googleAuthService.signOut));
  }

  /// 탈퇴한다. 서버가 거절하면 로그인을 그대로 두고 DioException을 던진다.
  Future<void> withdraw({String? password}) async {
    await _authApiClient.withdraw(password: password);
    await _tokenService.clearTokens();
    _leaveSession();
    unawaited(_quietly(_googleAuthService.signOut));
  }

  Future<void> _quietly(Future<void> Function() action) async {
    try {
      await action();
    } catch (e) {
      print('로그아웃 뒤처리 실패: ${e.runtimeType}');
    }
  }

  /// ==================================================
  /// 로그인 상태 여부 확인
  /// - 로컬 스토리지에 JWT 존재 여부로 판단
  /// ==================================================
  bool isLoggedIn() {
    return _tokenService.getAccessToken() != null;
  }
}
