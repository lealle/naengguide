import 'package:get/get.dart';
import 'package:get_storage/get_storage.dart';
import 'package:honbop_mate/chatting/service/chat_service.dart';
import 'package:honbop_mate/chatting/service/stomp_service.dart';
import 'package:honbop_mate/community/models/stomp_model.dart';

class ChatRoomController extends GetxController {
  ChatRoomController(this.roomId);

  final ChatStompService _stompService = Get.find<ChatStompService>();
  final ChatService _chatService = Get.find<ChatService>();

  final int roomId;

  /// 최근 글이 앞에 온다.
  final messages = <ChatMessageResponse>[].obs;
  final isLoading = false.obs;
  final historyFailed = false.obs;

  @override
  void onInit() {
    super.onInit();
    fetchChatHistory();
    // 끊겨 있던 동안 온 글을 채운다.
    ever(_stompService.isConnected, (connected) {
      if (connected) fetchChatHistory();
    });
    _stompService.enterRoom(roomId, (json) => _add(ChatMessageResponse.fromJson(json)));
  }

  @override
  void onClose() {
    _stompService.leaveRoom(roomId);
    super.onClose();
  }

  void _add(ChatMessageResponse message) {
    final known = messages.any((m) => m.messageId != null && m.messageId == message.messageId);
    if (!known) messages.insert(0, message);
  }

  Future<void> fetchChatHistory() async {
    isLoading.value = true;
    final history = await _chatService.fetchChatHistory(roomId);
    isLoading.value = false;
    historyFailed.value = history == null;
    if (history == null) return;

    final loaded = [for (final json in history) ChatMessageResponse.fromJson(json)];
    final ids = {for (final message in loaded) message.messageId};
    // 불러오는 사이 도착한 글을 잃지 않는다.
    final arrived = messages.where(
      (m) => m.messageId != null && !ids.contains(m.messageId) && _isNewerThan(m, loaded),
    );
    messages.assignAll([...arrived, ...loaded]);
  }

  bool _isNewerThan(ChatMessageResponse message, List<ChatMessageResponse> loaded) =>
      loaded.isEmpty || message.messageId! > (loaded.first.messageId ?? 0);

  /// 서버로 보냈으면 true. false면 화면이 입력한 글을 그대로 둔다.
  bool sendMessage(String text) {
    final userId = GetStorage().read<int>('userId');
    if (userId == null) return false;
    return _stompService.sendMessage(roomId, userId, text.trim());
  }
}
