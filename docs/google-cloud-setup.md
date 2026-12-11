# Google Cloud 설정 (Drive 업로드)

앱 코드에는 클라이언트 ID가 없다. Google이 패키지 이름과 서명 지문(SHA-1)으로 앱을 알아본다.
SH Sync에서 쓰는 Google Cloud 프로젝트에 Android 클라이언트만 하나 더 추가하면 된다.

1. https://console.cloud.google.com 에서 SH Sync용 프로젝트를 고른다.
2. API 및 서비스 > 사용자 인증 정보(또는 Google 인증 플랫폼 > 클라이언트) > 클라이언트 만들기 > 유형 **Android**
   - 패키지 이름: `io.github.leepy0.notirelay`
   - SHA-1 인증서 지문: `81:ED:D9:70:66:9E:C5:22:84:8B:B2:A4:28:AD:24:86:E3:E2:ED:76`
3. 앱 홈 화면 아래의 "Google Drive 연결"을 누르고 계정을 골라 허용한다.

이미 되어 있어야 하는 것 (SH Sync 설정 때 끝난 항목):

- Google Drive API 사용 설정
- OAuth 동의 화면의 범위에 `https://www.googleapis.com/auth/drive.file`
- 게시 상태 "프로덕션" (테스트 상태면 로그인이 7일마다 풀린다)

올라가는 위치:

```
내 드라이브/NotiRelay/
  raw/payment/YYYY-MM/YYYY-MM-DD.jsonl   결제 기록 (한 줄에 한 건)
  log/YYYY-MM/YYYY-MM-DD.jsonl           기록하지 않은 금액 알림 (후보 로그)
  meta/sync_log.jsonl                    업로드 이력
```

서명 키를 바꾸면 2번을 새 지문으로 다시 해야 한다. 지문 확인:

```
keytool -list -v -keystore C:\Users\ioi\.android-keys\notirelay.jks -alias notirelay
```
