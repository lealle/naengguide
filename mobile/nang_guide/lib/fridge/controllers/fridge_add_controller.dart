import 'package:dio/dio.dart';
import 'package:get/get.dart';
import 'package:honbop_mate/core/services/server_error.dart';
import 'package:honbop_mate/fridge/controllers/fridge_list_controller.dart';
import 'package:honbop_mate/fridge/models/ingredient_create_request.dart';
import 'package:honbop_mate/fridge/models/ingredient_resolve_model.dart';
import 'package:honbop_mate/fridge/services/fridge_api_service.dart';

class FridgeAddController extends GetxController {
  final FridgeApiService _apiService = Get.find<FridgeApiService>();

  // --- 1단계: Resolve 관련 상태 ---
  final RxString inputName = ''.obs;
  final Rx<IngredientResolveModel?> resolveResult = Rx<IngredientResolveModel?>(
    null,
  );
  final RxBool isResolving = false.obs;

  // --- 2단계: 최종 선택된 데이터 (Create 요청용) ---
  final RxnInt selectedItemId = RxnInt();
  final RxnInt selectedItemAliasId = RxnInt();
  final RxString displayItemName = ''.obs; // UI에 표시할 최종 재료명

  // --- 3단계: 추가 상세 정보 ---
  final RxDouble quantity = 1.0.obs;
  final RxString unit = '개'.obs;
  final Rx<DateTime> purchaseDate = DateTime.now().obs;
  final RxBool isCreating = false.obs;

  // ============================================================
  // 1️⃣ 재료 이름 해결 (Resolve)
  // ============================================================
  Future<void> resolveIngredient(String name) async {
    if (name.trim().isEmpty) return;

    try {
      isResolving.value = true;
      inputName.value = name;

      final result = await _apiService.resolveIngredient(name);
      _handleResolveLogic(result);
      resolveResult.value = result;
    } on DioException catch (e) {
      Get.snackbar('재료를 찾지 못했습니다', serverErrorMessage(e, fallback: '잠시 후 다시 시도해 주세요.'));
    } finally {
      isResolving.value = false;
    }
  }

  // Resolve 결과에 따른 자동 데이터 세팅
  void _handleResolveLogic(IngredientResolveModel result) {
    if (result.type == ResolveType.CONFIRM_ALIAS &&
        result.aliasCandidate != null) {
      // 별칭 확정 시 데이터 즉시 세팅
      selectedItemAliasId.value = result.aliasCandidate!.itemAliasId;
      selectedItemId.value = result.aliasCandidate!.itemId;
      displayItemName.value = result.aliasCandidate!.itemName;
    } else if (result.type == ResolveType.AI_PENDING) {
      // AI 추론 필요 시
      selectedItemId.value = null;
      selectedItemAliasId.value = null;
      displayItemName.value = inputName.value;
    }
  }

  // ============================================================
  // 2️⃣ 후보 아이템 선택 (PICK_ITEM인 경우 호출)
  // ============================================================
  void selectItemCandidate(ItemCandidate candidate) {
    selectedItemId.value = candidate.itemId;
    selectedItemAliasId.value = null;
    displayItemName.value = candidate.itemName;

    // 선택 후 다음 상세 입력 화면으로 이동하는 로직을 View에서 처리하거나 여기서 Get.to 호출
  }

  // ============================================================
  // 3️⃣ 최종 냉장고 아이템 생성 (Create)
  // ============================================================
  Future<void> createFridgeItem() async {
    try {
      isCreating.value = true;

      final request = IngredientCreateRequest(
        inputName: inputName.value,
        itemAliasId: selectedItemAliasId.value,
        itemId: selectedItemId.value,
        quantity: quantity.value,
        unit: unit.value,
        purchaseDate: purchaseDate.value,
      );

      final name = displayItemName.value;
      await _apiService.createFridgeItem(request);

      Get.find<FridgeListController>().fetchFridgeItems();
      clearFields();
      Get.back();
      Get.snackbar('성공', '$name을(를) 냉장고에 넣었습니다.');
    } on DioException catch (e) {
      // 입력한 내용은 그대로 두고 다시 누를 수 있게 한다.
      Get.snackbar('냉장고에 넣지 못했습니다', serverErrorMessage(e, fallback: '잠시 후 다시 시도해 주세요.'));
    } finally {
      isCreating.value = false;
    }
  }

  // 데이터 초기화 (다시 추가할 때 대비)
  void clearFields() {
    inputName.value = '';
    resolveResult.value = null;
    selectedItemId.value = null;
    selectedItemAliasId.value = null;
    quantity.value = 1.0;
  }
}
