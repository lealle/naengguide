import 'package:dio/dio.dart' as dio;
import 'package:flutter/material.dart';
import 'package:get/get.dart';
import 'package:honbop_mate/core/design/app_design.dart';
import 'package:honbop_mate/core/services/server_error.dart';
import 'package:honbop_mate/login/controller/auth_controller.dart';

/// 회원 탈퇴 확인 창. 비밀번호가 있는 계정이면 서버가 알려 주고, 그때 비밀번호 칸을 보여 준다.
class WithdrawalDialog extends StatefulWidget {
  const WithdrawalDialog({super.key});

  @override
  State<WithdrawalDialog> createState() => _WithdrawalDialogState();
}

class _WithdrawalDialogState extends State<WithdrawalDialog> {
  final _password = TextEditingController();
  bool _needsPassword = false;
  bool _busy = false;
  String? _error;

  @override
  void dispose() {
    _password.dispose();
    super.dispose();
  }

  Future<void> _submit() async {
    setState(() {
      _busy = true;
      _error = null;
    });
    try {
      // 성공하면 로그인 화면으로 넘어가면서 이 창도 닫힌다.
      await Get.find<AuthController>().withdraw(password: _needsPassword ? _password.text : null);
    } on dio.DioException catch (e) {
      if (!mounted) return;
      final data = e.response?.data;
      final code = data is Map ? data['code'] : null;
      final askPassword = !_needsPassword && code == 'PASSWORD_REQUIRED';
      setState(() {
        _busy = false;
        if (code == 'PASSWORD_MISMATCH') _password.clear();
        if (askPassword) {
          _needsPassword = true;
        } else {
          _error = serverErrorMessage(e, fallback: '탈퇴하지 못했습니다. 잠시 후 다시 시도해 주세요.');
        }
      });
    }
  }

  @override
  Widget build(BuildContext context) {
    return PopScope(
      canPop: !_busy,
      child: AlertDialog(
        scrollable: true,
        title: const Text('회원 탈퇴'),
        content: Column(
          mainAxisSize: MainAxisSize.min,
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            const Text('탈퇴하면 바로 처리되고 되돌릴 수 없습니다.'),
            const SizedBox(height: AppSpacing.md),
            const Text('냉장고 재료, 가계부, 알림, 프로필은 모두 지워집니다.'),
            const SizedBox(height: AppSpacing.md),
            const Text(
              '보낸 채팅과 참여자가 있는 공동구매 글은 이름만 "탈퇴한 사용자"로 바뀌어 남습니다. '
              '참여 중인 공동구매에서는 빠집니다.',
            ),
            if (_needsPassword) ...[
              const SizedBox(height: AppSpacing.lg),
              TextField(
                controller: _password,
                obscureText: true,
                autofocus: true,
                readOnly: _busy,
                decoration: const InputDecoration(labelText: '비밀번호'),
              ),
            ],
            if (_error != null) ...[
              const SizedBox(height: AppSpacing.md),
              Text(_error!, style: AppTextStyles.error),
            ],
          ],
        ),
        actions: [
          TextButton(onPressed: _busy ? null : () => Get.back(), child: const Text('취소')),
          TextButton(
            onPressed: _busy ? null : _submit,
            child: Text(_busy ? '처리 중' : '탈퇴하기', style: AppTextStyles.error),
          ),
        ],
      ),
    );
  }
}
