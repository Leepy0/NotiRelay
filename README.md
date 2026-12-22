# NotiRelay

결제 알림을 받아 Google Drive에 날짜별 jsonl 파일로 저장하는 개인용 Android 앱입니다.

- 모듈: `:core`(수집 규칙, 파서, 기록 모델. 순수 Kotlin) + `:app`(알림 수신, 저장, 업로드, 화면)
- 배포: main에 반영될 때마다 GitHub Actions가 빌드해 [`latest` 릴리스](https://github.com/Leepy0/NotiRelay/releases/tag/latest)의 `NotiRelay.apk`와 `version.json`을 교체합니다. 앱은 `version.json`을 읽어 새 버전을 안내합니다.
- 서명: 키는 레포에 없습니다. CI가 GitHub Actions Secret(`SIGNING_*`)에서 받아 서명합니다.
- 테스트: `./gradlew :core:test`
- 가계부 자동 분류: [`ledger/`](ledger/README.md) (시트에 붙여 쓰는 Apps Script. 앱과 따로 설치합니다)
