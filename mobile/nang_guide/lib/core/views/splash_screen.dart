import 'package:flutter/material.dart';
import 'package:get/get.dart';
import 'package:honbop_mate/login/controller/auth_controller.dart';

/// 첫 화면. 다음 화면으로 옮기는 일은 AuthController가 로그인 확인을 마치고 한다.
class SplashScreen extends StatelessWidget {
  const SplashScreen({super.key});

  @override
  Widget build(BuildContext context) {
    final auth = Get.find<AuthController>();
    return Scaffold(
      backgroundColor: Colors.white,
      body: SafeArea(
        child: Column(
          children: [
            Expanded(child: Center(child: Image.asset('assets/nang_guide.png'))),
            SizedBox(
              height: 140,
              child: Obx(
                () => auth.serverUnreachable.value
                    ? Column(
                        children: [
                          const Text(
                            '서버에 연결하지 못했습니다.\n인터넷 연결을 확인해 주세요.',
                            textAlign: TextAlign.center,
                          ),
                          const SizedBox(height: 12),
                          FilledButton(
                            onPressed: auth.checkLoginStatus,
                            child: const Text('다시 시도'),
                          ),
                        ],
                      )
                    : const SizedBox.shrink(),
              ),
            ),
          ],
        ),
      ),
    );
  }
}
