# 냉가이드 · 개인 개발 사본

팀 프로젝트의 백엔드와 Flutter 앱을 분리 보존한 비공개 사본입니다.

- Spring Boot: backend/Refrigerator
- Flutter: mobile/nang_guide

원본 기준: [백엔드](https://github.com/Tjoeun4/BackEnd/commit/f249bd409d4ce7c7847aff579f03ccefecc39095), [앱](https://github.com/Tjoeun4/FrontEnd/commit/b369aefb49f7373452836584a23f8249a4c2f6ad).

팀 Git 이력, 로컬 전용 파일, DB 시드 및 환경 설정, 실제 지도 키, 배포 설정은 이관하지 않았습니다. 앱 API 기본 주소는 Android 에뮬레이터에서 10.0.2.2:8080을 사용합니다. 다른 주소는 `flutter run --dart-define=API_HOST=<호스트>:<포트>`로 바꿉니다. `https` 서버는 `API_HOST=https://<도메인>`으로 적으며, 채팅도 `wss`로 접속합니다. 지도·DB 등 외부 연동은 개인 개발용 설정으로 교체 후 검증이 필요합니다. 팀 저장소에 추적되지 않은 OCR 소스와 테스트 자료는 이 초기 스냅샷에 포함되지 않았습니다.