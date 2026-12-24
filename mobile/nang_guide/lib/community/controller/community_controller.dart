import 'package:flutter/material.dart';
import 'package:get/get.dart';
import 'package:get_storage/get_storage.dart';
import 'package:honbop_mate/community/models/chat_message_request.dart';
import 'package:honbop_mate/community/services/gongu_service.dart';
import 'package:honbop_mate/core/services/api_service.dart';

class CommunityController extends GetxController {
  // final TokenService _tokenService = TokenService();
  // final AuthService _authService = AuthService();
  // Get.find<GonguService>()는 바인딩에서 등록된 인스턴스를 찾아옵니다. //필수입니다.
  final GonguService _gonguService = Get.find<GonguService>();
  final ApiService apiService;

  var isLoading = false
      .obs; // .obs는 GetX의 메소드 - 해당 변수를 관찰하겠다는 뜻. 값이 바뀌면 자신(Obx) 내부에 있는 위젯만 즉시 새로고침
  var errorMessage = ''.obs;

  // 선택된 카테고리 ID를 저장할 변수 (상단에 선언되어 있어야 함)
  var selectedCategoryId = Rxn<int?>(null);
  // 검색어 입력을 제어할 컨트롤러 추가
  final TextEditingController searchController = TextEditingController();

  @override
  void onClose() {
    searchController.dispose(); // 메모리 누수 방지
    super.onClose();
  }

  // 1. 서버에서 받아온 공구 방 리스트를 담을 변수
  var gonguRooms = [].obs;

  @override
  void onInit() {
    super.onInit();
    print('✅ CommunityController 생성됨');

    // 페이지 열리자마자 공구방 목록 불러오기
    fetchRooms();
  }

  CommunityController(this.apiService);
  final RxString selectedType = 'PERSONAL'.obs;

  final postList1 = <ChatMessageRequest2>[].obs;
  final currentIndex = 0.obs;
  final postListMap = <int, RxList<ChatMessageRequest2>>{}.obs;
  final nextStartAt = <int>[].obs;
  final subscribedUserIds = <int>{}.obs;
  final myUId = ''.obs;

  final myRooms = <ChatMessageRequest2>[].obs;

  final GetStorage _storage = Get.find<GetStorage>(); // GetStorage 인스턴스

  // =================================================
  // 1. 채팅방 가져오는 메서드 API 호출 함수
  // 2. 공구방 목록 불러오기
  // 3. 내 주위에 있는 개인방 목록 불러오기
  // =================================================
  // community_controller.dart
  Future<void> fetchRooms() => _load('all', _gonguService.getLocalGonguRooms);

  /// 입력한 낱말로 공구방을 찾는다. 비어 있으면 전체를 보여 준다.
  Future<void> searchRooms(String keyword) {
    final word = keyword.trim();
    if (word.isEmpty) return fetchRooms();
    return _load('search:$word', () => _gonguService.getLocalSearchRooms(word));
  }

  Future<void> filterByCategory(int? categoryId) {
    selectedCategoryId.value = categoryId; // UI 하이라이트용
    if (categoryId == null) return fetchRooms();
    return _load(
      'category:$categoryId',
      () => _gonguService.getLocalFilterCategoryRooms(categoryId),
    );
  }

  Future<void> retry() => _lastLoad == null ? fetchRooms() : _load(_shown, _lastLoad!);

  String _shown = '';
  Future<List<dynamic>?> Function()? _lastLoad;

  /// 서비스는 실패하면 null을 준다. 빈 목록과 구분해 알린다.
  Future<void> _load(String view, Future<List<dynamic>?> Function() request) async {
    if (view != _shown) gonguRooms.clear();
    _shown = view;
    _lastLoad = request;
    isLoading.value = true;

    final result = await request();
    if (_lastLoad != request) return; // 기다리는 사이 다른 목록을 열었다.
    if (result == null) {
      errorMessage.value = '게시글을 불러오지 못했습니다.';
    } else {
      errorMessage.value = '';
      gonguRooms.assignAll(result);
    }
    isLoading.value = false;
  }
}
