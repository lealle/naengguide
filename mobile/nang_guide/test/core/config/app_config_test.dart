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

    test('https 주소를 주면 채팅까지 암호화된 주소로 접속한다', () {
      final address = ServerAddress.parse('https://api.example.com');

      expect(address.serverUrl, 'https://api.example.com');
      expect(address.wsUrl, 'wss://api.example.com/ws-stomp');
    });

    test('http 주소나 호스트만 주면 지금처럼 암호화하지 않은 주소로 접속한다', () {
      for (final host in ['192.168.0.10:8080', 'http://192.168.0.10:8080']) {
        final address = ServerAddress.parse(host);

        expect(address.serverUrl, 'http://192.168.0.10:8080');
        expect(address.wsUrl, 'ws://192.168.0.10:8080/ws-stomp');
      }
    });

    test('주소 끝의 / 와 앞뒤 공백, 대문자 HTTPS 도 받아들인다', () {
      final address = ServerAddress.parse(' HTTPS://api.example.com:8443/ ');

      expect(address.serverUrl, 'https://api.example.com:8443');
      expect(address.wsUrl, 'wss://api.example.com:8443/ws-stomp');
    });

    test('경로가 붙거나 모르는 방식의 주소는 앱을 켤 때 바로 알린다', () {
      for (final host in ['', 'https://', 'ftp://api.example.com', 'https://api.example.com/api']) {
        expect(() => ServerAddress.parse(host), throwsFormatException, reason: host);
      }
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
