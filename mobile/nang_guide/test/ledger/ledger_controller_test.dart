import 'dart:async';

import 'package:dio/dio.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:get/get.dart' hide Response;
import 'package:honbop_mate/ledger/controller/ledger_controller.dart';

import '../support/fake_server.dart';

const monthly = '/expenses/monthly';
const summary = '/expenses/monthly/daily-summary';

late FakeServer server;

Map<String, dynamic> expense(int id, String title) => {
  'expenseId': id,
  'title': title,
  'amount': 1000,
  'spentAt': '2026-05-01T12:00:00',
  'category': 'MEAL',
  'memo': '',
};

Future<LedgerController> openMay() async {
  final ledger = Get.put(LedgerController());
  ledger.updateYearMonth(2026, 5);
  return ledger;
}

Future<void> loaded(LedgerController ledger) async {
  while (ledger.isLoading.value) {
    await Future<void>.delayed(const Duration(milliseconds: 5));
  }
}

void main() {
  setUp(() async {
    server = await startApp();
    server.onRequest(summary, (request) async {
      final month = int.parse(request.queryParameters['month']);
      return FakeServer.reply(200, {
        'year': 2026,
        'month': month,
        'monthTotalAmount': month * 1000,
        'dailyAmounts': [],
      });
    });
    server.on(monthly, 200, {'content': [expense(1, '점심')], 'totalPages': 1});
  });

  test('한 달 내역이 여러 쪽이면 모두 불러온다', () async {
    server.onRequest(monthly, (request) async {
      final page = int.parse(request.queryParameters['page']);
      return FakeServer.reply(200, {'content': [expense(page, '지출 $page')], 'totalPages': 3});
    });
    final ledger = await openMay();
    await loaded(ledger);

    expect(ledger.historyItems.map((e) => e.title), ['지출 0', '지출 1', '지출 2']);
    expect(ledger.totalExpense.value, 5000);
    expect(ledger.lastMonthTotal.value, 4000);
  });

  test('조회가 실패하면 알리고, 다른 달의 금액을 남기지 않는다', () async {
    final ledger = await openMay();
    await loaded(ledger);

    server.offline = true;
    ledger.nextMonth();
    await loaded(ledger);
    expect(ledger.loadFailed.value, isTrue);
    expect(ledger.historyItems, isEmpty);
    expect(ledger.totalExpense.value, 0);

    server.offline = false;
    await ledger.fetchData();
    expect(ledger.loadFailed.value, isFalse);
    expect(ledger.totalExpense.value, 6000);
  });

  test('늦게 온 이전 달 응답이 지금 달을 덮지 않는다', () async {
    final mayAnswer = Completer<void>();
    server.onRequest(monthly, (request) async {
      final month = request.queryParameters['month'];
      if (month == '5') await mayAnswer.future;
      return FakeServer.reply(200, {'content': [expense(1, '$month월')], 'totalPages': 1});
    });
    final ledger = await openMay();
    ledger.nextMonth();
    await loaded(ledger);
    mayAnswer.complete();
    await Future<void>.delayed(const Duration(milliseconds: 50));

    expect(ledger.historyItems.single.title, '6월');
    expect(ledger.totalExpense.value, 6000);
  });
}
