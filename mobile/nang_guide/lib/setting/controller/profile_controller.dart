import 'dart:io';

import 'package:get/get.dart';
import 'package:honbop_mate/core/services/user_service.dart';
import 'package:image_picker/image_picker.dart';

class ProfileController extends GetxController {
  final UserService _userService = UserService();

  var nickname = "".obs;
  var neighborhood_display_name = "".obs;
  var isLoading = false.obs;
  var isLoginSuccess = false.obs;
  var selectedImage = Rxn<File>();
  final ImagePicker _picker = ImagePicker();
  var profileImageUrl = ''.obs;

  @override
  onInit() {
    super.onInit();
    fetchUserProfile(); // 화면 로드 시 실행하라
    // _checkAuthStatus();
  }

  Future<void> pickImage() async {
    final XFile? pickedFile = await _picker.pickImage(
      source: ImageSource.gallery,
    );

    if (pickedFile != null) {
      // .value를 통해 값을 업데이트하면 Obx가 감지합니다.
      selectedImage.value = File(pickedFile.path);
    }
  }

  Future<void> fetchUserProfile() async {
    try {
      isLoading.value = true;

      final result = await _userService.getMyProfile();

      if (result != null) {
        nickname.value = result['nickname'] ?? '이름 없음';
        profileImageUrl.value = result['profileImageUrl'] ?? '';
        neighborhood_display_name.value =
            result['neighborhoodDisplayName'] ?? '지역 미설정';
      } else {
        print("⚠️ 데이터는 왔으나 nickname 키가 없습니다: $result");
      }
    } catch (e) {
      print("❌ 에러 발생: $e");
    } finally {
      isLoading.value = false;
    }
  }

  /// 고른 사진을 올린다. 실패하면 false를 준다.
  Future<bool> saveProfileImg() async {
    final imageFile = selectedImage.value;
    if (imageFile == null) return true;

    final uploadedUrl = await _userService.UserImagePost(imageFile);
    if (uploadedUrl == null) return false;
    await fetchUserProfile();
    return true;
  }
}
