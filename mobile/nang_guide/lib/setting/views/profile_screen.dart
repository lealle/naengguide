import 'package:flutter/material.dart';
import 'package:flutter/widgets.dart';
import 'package:get/get.dart';
import 'package:honbop_mate/core/design/app_design.dart';
import 'package:honbop_mate/core/navigation/widgets/app_nav_bar.dart';
import 'package:honbop_mate/login/controller/auth_controller.dart';
import 'package:honbop_mate/setting/controller/profile_controller.dart';
import 'package:honbop_mate/setting/views/profile_edit_screen.dart';
import 'package:honbop_mate/setting/views/withdrawal_dialog.dart';

class ProfileScreen extends StatelessWidget {
  const ProfileScreen({super.key});

  @override
  Widget build(BuildContext context) {
    // 컨트롤러 등록
    final profileController = Get.put(ProfileController());
    
    return Scaffold(
      backgroundColor: Colors.white,
      // 상단바: 로그아웃 버튼 제외 적용
      appBar: AppNavBar(title: "내 프로필", showLogoutAction: false),
      body: SingleChildScrollView(
        child: Padding(
          padding: AppSpacing.screenPadding,
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              const SizedBox(height: 20),
              // 1. 상단 프로필
              _buildProfileCard(profileController),
              const SizedBox(height: 30),
              // 2. 설정 섹션
              _buildMenuSection([
                _buildMenuItem(
                  "로그아웃",
                  onTap: () => Get.find<AuthController>().logout(),
                ),
              ]),
              const SizedBox(height: 20),
              // 3. 서비스 메뉴 섹션
              _buildMenuSection([
                _buildMenuItem(
                  "보유 조미료 관리",
                  onTap: () {
                    // 기존: showSeasoningSurveyDialog(context);
                    // 수정: 관리 페이지로 이동 (라우트 이름은 AppRoutes 설정에 따라 변경)
                    Get.toNamed('/pantry-management');
                  },
                ),
              ]),
              TextButton(
                onPressed: () => Get.dialog(const WithdrawalDialog(), barrierDismissible: false),
                child: Text(
                  '회원 탈퇴',
                  style: AppTextStyles.bodyMedium.copyWith(
                    color: AppColors.textSecondary,
                    decoration: TextDecoration.underline,
                  ),
                ),
              ),
              const SizedBox(height: 40),
            ],
          ),
        ),
      ),
    );
  }

  // 상단 프로필 카드 (이미지, 이름, 정보 수정 버튼)
  Widget _buildProfileCard(ProfileController profileController) {
    return Container(
      padding: const EdgeInsets.all(20),
      decoration: BoxDecoration(
        color: const Color(0xFFFFF9E5),
        borderRadius: BorderRadius.circular(20),
      ),
      child: Row(
        children: [
          GestureDetector(
            child: // 1. 프로필 이미지 부분 (상태에 따라 자동 갱신)
          
            // GestureDetector 내부의 Obx 부분을 아래 코드로 교체하세요.
Obx(() {
  final String url = profileController.profileImageUrl.value;
  final bool hasImage = url.trim().isNotEmpty;

  return Container(
    width: 60,
    height: 60,
    decoration: BoxDecoration(
      shape: BoxShape.circle,
      border: Border.all(color: Colors.grey.withOpacity(0.2)), // 원형 테두리 살짝
      color: Colors.white, 
    ),
    child: ClipOval(
      child: hasImage
          ? Image.network(
              url,
              fit: BoxFit.cover,
              // [팁] 너무 큰 이미지는 아래처럼 cache 크기를 지정하면 훨씬 잘 뜹니다.
              cacheWidth: 180, 
              cacheHeight: 180,
              errorBuilder: (context, error, stackTrace) => 
                const Icon(Icons.broken_image, color: Colors.red),
            )
          : const Icon(Icons.person, size: 40, color: Colors.grey),
    ),
  );
})
          ),
          const SizedBox(width: 15),
          Expanded(
            child: Obx(
              () => Text(
                profileController.nickname.value, // 상태에 따라 자동 갱신
                style: AppTextStyles.heading3,
              ),
            ),
          ),
          GestureDetector(
            onTap: () {
              Get.to(() => ProfileEditScreen());
            },
            child: Text(
              '사진 바꾸기',
              style: AppTextStyles.bodyMedium.copyWith(
                color: AppColors.textSecondary,
                decoration: TextDecoration.underline,
              ),
            ),
          ),
        ],
      ),
    );
  }

  // 메뉴 리스트 섹션 위젯
  Widget _buildMenuSection(List<Widget> items) {
    return Column(
      children: items
          .map(
            (item) => Padding(
              padding: EdgeInsets.only(bottom: AppSpacing.md),
              child: item,
            ),
          )
          .toList(),
    );
  }

  // 개별 메뉴 아이템 위젯
  Widget _buildMenuItem(String title, {Widget? trailing, VoidCallback? onTap}) {
    return Container(
      decoration: BoxDecoration(
        border: Border.all(color: AppColors.grey200),
        borderRadius: AppBorderRadius.cardRadius,
      ),
      child: ListTile(
        title: Text(
          title,
          style: AppTextStyles.bodyMedium.copyWith(fontWeight: FontWeight.w500),
        ),
        trailing:
            trailing ??
            const Icon(
              Icons.arrow_forward_ios,
              size: 16,
              color: AppColors.textSecondary,
            ),
        onTap: onTap, // 로그아웃 클릭하면 로그인 화면으로 이동하고 스택 제거가 됨
      ),
    );
  }
}
