
import 'package:flutter/material.dart';
import 'package:get/get.dart';
import 'package:honbop_mate/setting/controller/profile_controller.dart';

class ProfileEditScreen extends StatefulWidget {
  const ProfileEditScreen({super.key});

  @override
  State<ProfileEditScreen> createState() => _ProfileEditScreenState();
}

class _ProfileEditScreenState extends State<ProfileEditScreen> {
  // 컨트롤러 주입
  final controller = Get.put(ProfileController());

  @override
  Widget build(BuildContext context) {
    return Scaffold(
      backgroundColor: Colors.white,
      appBar: AppBar(
        title: Text("프로필 사진 수정"),
        elevation: 0,
        leading: IconButton(
          onPressed: () => Get.back(), // 뒤로 가기
          icon: Icon(Icons.close),
        ),
        actions: [
          TextButton(
            onPressed: () async {
              if (controller.selectedImage.value == null) return Get.back();
              Get.dialog(
                const Center(child: CircularProgressIndicator()),
                barrierDismissible: false,
              );
              final saved = await controller.saveProfileImg();
              Get.back(); // 로딩 닫기
              if (!saved) {
                Get.snackbar('저장하지 못했습니다', '연결을 확인하고 다시 시도해 주세요.');
                return;
              }
              Get.back();
              Get.snackbar('저장했습니다', '프로필 사진을 바꿨습니다.');
            },
            child: const Text(
              "완료", 
              style: TextStyle(color: Colors.orange, fontSize: 16, fontWeight: FontWeight.bold)
            ),
          )
        ],
      ),
      body: SingleChildScrollView(
        // 1. 전체 본문에 좌우 여백(Padding) 추가
        padding: const EdgeInsets.symmetric(horizontal: 25),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            const SizedBox(height: 30),

            // 프로필 이미지 섹션
            Center(
                        child: Obx(() => GestureDetector(
                        onTap: () => controller.pickImage(),
                        child: Container(
                          width: 120,
                          height: 120,
                          decoration: BoxDecoration(
                            color: Colors.grey[200],
                            shape: BoxShape.circle,
                            image: controller.selectedImage.value != null
                                ? DecorationImage(
                                    image: FileImage(controller.selectedImage.value!),
                                    fit: BoxFit.cover,
                                  )
                                : null,
                          ),
                          child: controller.selectedImage.value == null
                              ? const Icon(Icons.camera_alt, size: 40)
                              : null,
                        ),
          )),
            ),
          ],
        ),
      ),
    );
  }
}
