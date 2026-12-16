import 'dart:io';

import 'package:get/get.dart';
import 'package:dio/dio.dart' as dio;
import 'package:get_storage/get_storage.dart';
import 'package:honbop_mate/core/services/token_service.dart';
import 'package:honbop_mate/routes/app_routes.dart';

class UserService extends GetxService {
  final dio.Dio _dio =
      Get.find<dio.Dio>(); // Base URL이 http://10.0.2.2:8080/api 로 설정된채로 가져와짐
  final GetStorage _storage = Get.find<GetStorage>();
  final TokenService _tokenService = Get.find<TokenService>();

  @override
  void onInit() {
    super.onInit();
    _dio.interceptors.add(
      dio.InterceptorsWrapper(
        onRequest: (options, handler) async {
          final token = _tokenService.getAccessToken();
          if (token != null && options.headers['Authorization'] == null) {
            options.headers['Authorization'] = 'Bearer $token';
          }
          print('REQUEST[${options.method}] => PATH: ${options.path}');
          return handler.next(options);
        },
        onResponse: (response, handler) {
          print(
            'RESPONSE[${response.statusCode}] => PATH: ${response.requestOptions.path}',
          );
          return handler.next(response);
        },
        onError: (dio.DioException e, handler) async {
          print(
            'ERROR[${e.response?.statusCode}] => PATH: ${e.requestOptions.path}',
          );

          if (e.response?.statusCode == 401) {
            // Check if the current request is for refreshing token, if so, do not retry
            if (e.requestOptions.path != '/v1/auth/refresh-token') {
              // Note: ensure this path matches your TokenService's refresh endpoint
              print(
                'AuthApiClient: 401 Unauthorized. Attempting to refresh token...',
              );
              bool refreshed = await _tokenService.refreshToken();

              if (refreshed) {
                print(
                  'AuthApiClient: Token refreshed. Retrying original request.',
                );
                // Create a new requestOptions with the new token
                final newAccessToken = _tokenService.getAccessToken();
                final dio.RequestOptions requestOptions = e.requestOptions;
                requestOptions.headers['Authorization'] =
                    'Bearer $newAccessToken';

                // Retry the original request with new token
                try {
                  final response = await _dio.fetch(requestOptions);
                  return handler.resolve(response);
                } on dio.DioException catch (retryError) {
                  return handler.next(retryError);
                }
              } else {
                print(
                  'AuthApiClient: Failed to refresh token. Redirecting to login.',
                );
                await _tokenService
                    .clearTokens(); // Clear tokens if refresh failed
                Get.offAllNamed(
                  AppRoutes.LOGIN,
                ); // Redirect to login selection screen
                return handler.next(e); // Propagate the error after redirection
              }
            }
          }
          return handler.next(e);
        },
      ),
    );
  }

  /// =================================================
  /// 유저 검색하는 함수
  //  경로 : /api/user/me
  //  Method : GET
  //  설명 : 현재 로그인한 유저의 정보를 가져옵니다.
  // =================================================
  Future<Map<String, dynamic>?> getMyProfile() async {
    try {
      // 로그 테스트입니다.. 잘 들어가는지 확인하기위함
      print('========== getMyProfile SERVICE ==========');
      print('baseUrl : ${_dio.options.baseUrl}');
      print('=======================================');

      final response = await _dio.get('/user/me');
      print('========== RESPONSE ==========');
      print('statusCode: ${response.statusCode}');
      print('================================');

      if (response.statusCode == 200) {
        return response.data;
      }
      return null;
    } catch (e) {
      print('JSON Parsing Error: $e');
      return null;
    }
  }

  /// =================================================
  /// 유저 이미지 넣는 함수
  //  경로 : /api/user/me
  //  Method : POST
  //  설명 : 현재 로그인한 유저의 프로필 이미지를 업로드합니다.
  // =================================================
  Future<String?> UserImagePost(File? file) async {
    if (file == null) return null; // 파일이 없으면 바로 리턴

    try {
      print('========== UserImagePost SERVICE ==========');
      print('baseUrl : ${_dio.options.baseUrl}');

      // 1. FormData 구성
      final formData = dio.FormData();

      // 2. 파일 추가 (Key는 'file')
      formData.files.add(
        MapEntry(
          'file',
          await dio.MultipartFile.fromFile(
            file.path,
            filename: file.path.split('/').last,
            // 디오 미디어 타입 설정 (가장 표준적인 방식)
            contentType: dio.DioMediaType('image', 'jpeg'),
          ),
        ),
      );

      // 3. POST 요청 (반드시 data: formData를 넣어줘야 함)
      final response = await _dio.post(
        '/user/me/image', // baseUrl에 /api가 있다면 /user/me/image만 작성
        data: formData, // 👈 이 부분이 누락되면 서버가 데이터를 못 받음
        options: dio.Options(
          contentType: 'multipart/form-data', // 👈 명시적으로 설정
        ),
      );

      print('========== RESPONSE ==========');
      print('statusCode: ${response.statusCode}');
      print('data: ${response.data}');

      if (response.statusCode == 200) {
        // 서버 응답이 String이므로 그대로 반환
        return response.data.toString();
      }
      return null;
    } catch (e) {
      print('❌ 전송 에러: $e');
      return null;
    }
  }
}
