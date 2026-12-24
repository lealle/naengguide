import 'package:flutter/material.dart';
import 'package:geocoding/geocoding.dart';
import 'package:get/get.dart';
import 'package:google_maps_flutter/google_maps_flutter.dart';
import 'package:honbop_mate/chatting/service/chat_service.dart';
import 'package:honbop_mate/community/services/gongu_service.dart';

class PostDetailController extends GetxController {
  // 함수사용할꺼임
  final GonguService _gonguService = Get.find<GonguService>();
  final ChatService _chatService = Get.find<ChatService>();

  // 넘겨받은 ID (CommunityScreen에서 보낸 idValue)
  int? postId; // Nullable로 선언
  late final int totalPrice; // 여기에 int 값이 제대로 담겨야 함

  // Get.arguments에 userId가 들어있다고 가정할 때
  late final int userId = Get.arguments['userId'];

  var postData = <String, dynamic>{}.obs;
  var locationLatLng = Rxn<LatLng>(); // 위도, 경도를 담은 변수
  var isLoading = true.obs;

  var isFavorite = false.obs; // 좋아요 상태
  bool _isJoining = false; // 참여 확인·요청 진행 중 여부

  @override
  void onInit() {
    super.onInit();

    var idParam = Get.parameters['postId'];

    if (idParam != null) {
      postId = int.parse(idParam);
      loadDetail();
    } else {
      // 🔍 여기서 어떤 이름으로 들어왔는지 다 보여줍니다.
      print("❌ 못 찾음! 실제 들어온 값들: ${Get.parameters.keys}");
      Get.snackbar("에러", "파라미터 이름이 맞지 않습니다.");
    }
  }

  Future<void> loadDetail() async {
    isLoading.value = true;
    final result = await _gonguService.getLocalGonguRoomDetails(postId!);
    if (result is Map<String, dynamic>) {
      postData.value = result;

      // DB의 MEET_PLACE_TEXT 컬럼 값이 'meetPlaceText' 키로 들어온다고 가정
      String? address = result['meetPlaceText'];

      if (address != null && address.isNotEmpty) {
        await setLocationFromAddress(address);
      }
    }
    isLoading.value = false;
  }

  // 좋아요 토글 로직 // 수정요망
  void toggleFavorite() async {
    final int? postId = postData['postId'];
    if (postId == null) return; // 상세 정보를 아직 못 받았으면 무시합니다.

    // 🎯 서버는 이미 토큰을 통해 '나'를 알고 있고, '글 ID'도 받았습니다.
    // 서버 로직: 테이블에 데이터가 있으면 DELETE, 없으면 INSERT (이미 덕배님이 확인한 로그!)
    final success = await _gonguService.favoriteGonguRoom(postId);

    if (success == true) {
      // 🎯 서버가 성공했다고 하면, 그냥 상태를 반전시키면 됩니다.
      // 어차피 서버가 DB를 알아서 뒤집어(Toggle) 줬으니까요.
      isFavorite.value = !isFavorite.value;

      Get.snackbar(
        "알림",
        isFavorite.value ? "찜 목록에 추가! ❤️" : "찜 목록에서 제거! 🤍",
        snackPosition: SnackPosition.BOTTOM,
        backgroundColor: Colors.black,
        colorText: Colors.white,
        duration: const Duration(seconds: 1),
      );
    } else {
      Get.snackbar("에러", "처리 중 오류가 발생했습니다.");
    }
  }

  // PostDetailController.dart 내부
  Future<void> joinGroupBuy() async {
    // 확인창이 떠 있거나 요청을 처리하는 동안 다시 누르면 무시합니다.
    if (_isJoining) return;
    final int? postId = postData['postId'];
    if (postId == null) return; // 상세 정보를 아직 못 받았으면 무시합니다.

    _isJoining = true;
    try {
      if (await _confirmJoin()) await _joinAndEnterChat(postId);
    } finally {
      _isJoining = false;
    }
  }

  /// 참여 확인창을 띄우고 "참여"를 눌렀는지 돌려줍니다.
  Future<bool> _confirmJoin() async {
    var confirmed = false;
    await Get.defaultDialog<void>(
      title: "참여 확인",
      middleText: "이 공동구매에 참여하시겠습니까?",
      textConfirm: "참여",
      textCancel: "취소",
      confirmTextColor: Colors.white,
      onConfirm: () {
        if (confirmed) return; // 연달아 눌러 뒤 화면까지 닫히는 것을 막습니다.
        confirmed = true;
        // Get.back()은 스낵바가 떠 있으면 스낵바만 닫아서 직접 닫습니다.
        Get.key.currentState?.pop();
      },
    );
    return confirmed;
  }

  /// 참여가 확정된 경우에만 공구 채팅방에 들어갑니다.
  Future<void> _joinAndEnterChat(int postId) async {
    final result = await _gonguService.joinGonguRoom(postId);

    if (result.joined) {
      try {
        await _gonguService.createGonguChattingRoom(postId);
        Get.snackbar("성공", result.message);
      } catch (_) {
        // 이미 참여한 사용자의 재신청은 서버가 성공으로 답하므로 다시 누르면 입장을 재시도합니다.
        Get.snackbar("알림", "참여는 완료됐지만 채팅방에 들어가지 못했습니다. 참여하기를 다시 눌러주세요.");
      }
    } else {
      Get.snackbar("알림", result.message);
    }

    // 데이터 다시 불러와서 인원 수 갱신
    await loadDetail();
  }

  // 🎯 핵심: 주소를 좌표로 변환하는 함수
  Future<void> setLocationFromAddress(String address) async {
    try {
      // 주소를 통해 위치 정보(좌표) 리스트를 가져옵니다.
      List<Location> locations = await locationFromAddress(address);

      if (locations.isNotEmpty) {
        // 가장 정확한 첫 번째 좌표를 사용합니다.
        locationLatLng.value = LatLng(
          locations[0].latitude,
          locations[0].longitude,
        );
      }
    } catch (e) {
      print("좌표 변환 실패: $e");
      // 변환 실패 시 기본 좌표(예: 서울 시청 등)를 넣어주거나 로딩을 유지합니다.
      locationLatLng.value = const LatLng(37.5665, 126.9780);
    }
  }
}
