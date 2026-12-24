import 'package:get/get.dart';
import 'package:dio/dio.dart' as dio;
import 'package:honbop_mate/fridge/models/fridge_item_model.dart';
import 'package:honbop_mate/fridge/models/ingredient_create_request.dart';
import 'package:honbop_mate/fridge/models/ingredient_resolve_model.dart';

class FridgeApiService extends GetxService {
  /// 공통 설정을 공유하는 Dio 인스턴스 주입
  final dio.Dio _dio = Get.find<dio.Dio>();

  // ============================================================
  // 1️⃣ 냉장고 재료 목록 조회 (유통기한 순)
  // ============================================================
  Future<List<FridgeItemModel>> getFridgeItems() async {
    final response = await _dio.get('/fridge/items');
    final List<dynamic> data = response.data;
    return data.map((json) => FridgeItemModel.fromJson(json)).toList();
  }

  // ============================================================
  // 2️⃣ 재료 이름 해결 (Resolve)
  // - 사용자가 입력한 이름이 DB에 있는지 확인
  // ============================================================
  Future<IngredientResolveModel> resolveIngredient(String inputName) async {
    final response = await _dio.post(
      '/fridge/ingredients/resolve',
      data: {'inputName': inputName},
    );
    return IngredientResolveModel.fromJson(response.data);
  }

  // ============================================================
  // 3️⃣ 냉장고 재료 최종 생성 (Create)
  // ============================================================
  Future<void> createFridgeItem(IngredientCreateRequest request) async {
    await _dio.post('/fridge/ingredients', data: request.toJson());
  }

  // ============================================================
  // 4️⃣ 냉장고 재료 삭제 (Soft Delete)
  // ============================================================
  Future<bool> deleteFridgeItem(int fridgeItemId) async {
    try {
      final response = await _dio.delete('/fridge/items/$fridgeItemId');
      // 백엔드 명세에 따라 204 No Content를 성공으로 처리
      return response.statusCode == 200 || response.statusCode == 204;
    } catch (e) {
      print('재료 삭제 실패: $e');
      return false;
    }
  }
}
