import 'dart:io';

import 'package:flutter_test/flutter_test.dart';
import 'package:honbop_mate/core/config/app_config.dart';

void main() {
  group('AppConfig', () {
    test('defaults to the Android emulator host when API_HOST is not set', () {
      expect(AppConfig.apiHost, '10.0.2.2:8080');
      expect(AppConfig.serverUrl, 'http://10.0.2.2:8080');
      expect(AppConfig.apiBaseUrl, 'http://10.0.2.2:8080/api');
      expect(AppConfig.wsUrl, 'ws://10.0.2.2:8080/ws-stomp');
    });

    test('lib/ has no hard-coded server host outside AppConfig', () {
      // 127.0.0.1 is the in-app loopback server (address search WebView), not a backend host.
      final hostPattern = RegExp(r'''['"](?:https?|wss?)://(?!127\.)(?:\d{1,3}\.){3}\d{1,3}''');
      final offenders = <String>[];
      for (final entity in Directory('lib').listSync(recursive: true)) {
        if (entity is! File || !entity.path.endsWith('.dart')) continue;
        if (entity.path.replaceAll(r'\', '/').endsWith('core/config/app_config.dart')) continue;
        final lines = entity.readAsLinesSync();
        for (var i = 0; i < lines.length; i++) {
          if (hostPattern.hasMatch(lines[i])) offenders.add('${entity.path}:${i + 1}');
        }
      }
      expect(offenders, isEmpty);
    });
  });
}
