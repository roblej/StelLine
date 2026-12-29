# StelLine AlertApp

StelLine의 Android 알림 수집 앱입니다. 네이버 카페 앱의 새 알림을 이벤트 기반으로 감지해 StelLine 백엔드로 전달합니다. 백엔드는 로컬 LLM 분석이 활성화되어 있으면 알림을 분석 큐에 등록하고, 그렇지 않으면 공개 검색으로 fallback합니다.

## 현재 기능

- Android 알림 접근 권한 상태를 확인합니다.
- 시스템 알림 접근 설정 화면으로 이동합니다.
- 네이버 카페 앱 package allowlist를 적용합니다.
- 카페명·작성자명 키워드로 필터링합니다.
- 묶음 알림 여부를 `isGroupSummary`로 기록합니다.
- 허용된 알림 필드를 JSONL로 앱 내부 저장소에 저장합니다.
- 최근 100건 목록과 JSON 상세 보기를 제공합니다.
- 서버 중복 제거 후보인 `payloadHash`를 생성합니다.
- 설정한 StelLine 서버로 알림 payload를 HTTP POST로 전송합니다.
- 전송 성공·실패 상태와 HTTP 응답을 수집 로그에 기록합니다.
- 같은 알림을 대표하는 묶음 요약 알림은 저장하되 서버 전송은 생략합니다.
- 전송 실패 알림을 `failed_notifications.jsonl`에 기록하고, 60초 간격·최대 10회까지 재전송 워커로 재시도합니다.
- 설정한 `COLLECTOR_API_TOKEN`을 `Authorization: Bearer` 헤더로 전송합니다(비어 있으면 헤더 생략).
- 기기 ID·리스너 연결 상태·수신/전송/재전송 카운터를 heartbeat로 주기적으로 보고합니다(연결 시·알림 전송 후·5분 주기, 실패 알림 재전송 포함).

기본 네이버 카페 package 설정은 다음과 같습니다.

```text
com.nhn.android.navercafe
```

기기에 설치된 실제 package가 다르면 다음 명령으로 확인한 뒤 앱 설정에서 변경합니다.

```bash
adb shell pm list packages | rg -i 'naver|cafe'
```

## 빌드

```bash
cd apps/alert-app
./gradlew assembleDebug
```

생성되는 APK 경로는 다음과 같습니다.

```text
app/build/outputs/apk/debug/app-debug.apk
```

## 설치

USB 디버깅을 허용한 Android 기기를 연결합니다.

```bash
adb devices
./gradlew installDebug
```

설치 후 다음 순서로 설정합니다.

1. 앱을 실행합니다.
2. `알림 접근 설정 열기`를 누릅니다.
3. `StelLine 네이버 카페 알림 수집기` 권한을 허용합니다.
4. 처음에는 카페명과 작성자명을 비워 package 필터만 적용합니다.
5. 서버 주소를 입력하고 저장합니다.
6. 실제 네이버 카페 공지 알림을 받은 뒤 수집된 JSON과 `deliveryStatus`를 확인합니다.
7. 알림 필드가 확인되면 카페명·작성자명 키워드를 입력해 필터를 좁힙니다.

## 서버 연결

앱은 아래 엔드포인트로 요청을 전송합니다.

```text
POST {서버 주소}/api/v1/notifications/naver-cafe
POST {서버 주소}/api/v1/notifications/heartbeat
```

서버에 `COLLECTOR_API_TOKEN`을 설정한 경우 앱 설정에 같은 값을 입력하면 두 요청 모두 `Authorization: Bearer <token>` 헤더로 전송됩니다. 토큰을 비워 두면 인증 헤더를 보내지 않습니다.

heartbeat 요청은 기기 ID, 리스너 연결 상태, 수신·전송 성공·실패 카운터, 재전송 대기 건수와 앱 버전을 서버에 보고합니다. 연결 시, 알림 전송 후(5초 스로틀), 5분 주기로 전송합니다.

개발 환경별 서버 주소는 다음과 같습니다.

- USB 연결 실제 기기: `adb reverse tcp:8080 tcp:8080`을 실행한 뒤 기본값 `http://127.0.0.1:8080`을 사용합니다.
- Android 에뮬레이터: `http://10.0.2.2:8080`을 사용합니다.
- 같은 Wi-Fi의 실제 기기: `http://<개발 PC의 LAN IP>:8080`을 사용합니다.

로컬 HTTP는 debug 빌드에서만 허용합니다. release 빌드는 HTTPS 서버 주소가 필요합니다. 현재 운영 환경에서는 Tailscale 내부망의 HTTP 서버 주소로 debug APK를 실행합니다.

## 수집 payload

주요 필드는 다음과 같습니다.

- `sourcePackage`
- `notificationKey`
- `notificationId`
- `postedAtEpochMillis`
- `receivedAtEpochMillis`
- `channelId`
- `category`
- `groupKey`
- `hasContentIntent`
- `title`
- `text`
- `bigText`
- `subText`
- `infoText`
- `textLines`
- `payloadHash` (`sourcePackage`, `postedAtEpochMillis`, `title`, `text`, `bigText`, `textLines`를 SHA-256으로 해시)

`hasContentIntent=true`는 알림을 눌렀을 때 열 동작이 있다는 뜻일 뿐, 원문 URL을 확보했다는 뜻은 아닙니다.

## 현재 제약

- 미전송 알림 큐는 JSONL 파일 기반으로 동작하며, 재전송 워커는 앱 프로세스 수명에 의존합니다(프로세스 종료나 기기 재부팅 후에는 자동 재시도가 이어지지 않습니다).
- 현재 운영 수집기는 Tailscale 내부망에서 debug APK로 HTTP 서버 주소에 연결합니다. HTTPS 서버 URL도 지원하지만(release 빌드는 HTTPS 필수), 기기별 인증과 요청 서명은 아직 구현되어 있지 않으며 공유 `COLLECTOR_API_TOKEN` Bearer 헤더만 사용합니다.
