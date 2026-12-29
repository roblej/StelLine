# StelLine AlertApp

네이버 카페 앱의 새 알림을 Android에서 이벤트 기반으로 감지하는 기술 검증용 앱이다.

조건에 맞는 알림을 수집하면 Spring 서버로 payload를 전송하고, 서버의 네이버
카페글 제목 검색을 트리거한다.

## 현재 기능

- Android 알림 접근 권한 상태 확인
- 시스템 알림 접근 설정 화면 이동
- 네이버 카페 앱 package allowlist
- 카페명·작성자명 키워드 필터
- 묶음 알림 여부를 `isGroupSummary`로 기록
- 허용된 알림 필드를 JSONL로 앱 내부 저장소에 저장
- 최근 100건 목록 및 JSON 상세 보기
- 서버 중복 제거 후보인 `payloadHash` 생성
- 설정한 Spring 서버로 알림 payload HTTP POST
- 전송 성공·실패 상태와 HTTP 응답을 수집 로그에 기록
- 같은 알림을 대표하는 묶음 요약 알림은 저장하되 서버 전송은 생략
- 설정한 `COLLECTOR_API_TOKEN`을 `Authorization: Bearer` 헤더로 전송(비어 있으면 헤더 생략)
- 기기 ID·리스너 연결 상태·수신/전송/재전송 카운터를 heartbeat로 주기 보고(연결 시·알림 전송 후·5분 주기, 실패 알림 재전송 포함)

기본 네이버 카페 package 설정:

```text
com.nhn.android.navercafe
```

기기에 설치된 실제 package가 다르면 다음 명령으로 확인한 뒤 앱 설정에서 변경한다.

```bash
adb shell pm list packages | rg -i 'naver|cafe'
```

## 빌드

```bash
cd apps/alert-app
./gradlew assembleDebug
```

생성 APK:

```text
app/build/outputs/apk/debug/app-debug.apk
```

## 설치

USB 디버깅을 허용한 Android 기기를 연결한다.

```bash
adb devices
./gradlew installDebug
```

설치 후:

1. 앱을 실행한다.
2. `알림 접근 설정 열기`를 누른다.
3. `StelLine 네이버 카페 알림 수집기` 권한을 허용한다.
4. 처음에는 카페명과 작성자명을 비워 package 필터만 적용한다.
5. 서버 주소를 입력하고 저장한다.
6. 실제 네이버 카페 공지 알림을 받은 뒤 수집된 JSON과 `deliveryStatus`를
   확인한다.
7. 알림 필드가 확인되면 카페명·작성자명 키워드를 입력해 필터를 좁힌다.

## 서버 연결

앱은 아래 엔드포인트로 payload를 전송한다.

```text
POST {서버 주소}/api/v1/notifications/naver-cafe
POST {서버 주소}/api/v1/notifications/heartbeat
```

서버에 `COLLECTOR_API_TOKEN`을 설정한 경우 앱 설정에 같은 값을 입력하면 두
요청 모두 `Authorization: Bearer <token>` 헤더로 전송됩니다. 토큰을 비워 두면
인증 헤더를 보내지 않습니다. heartbeat 요청은 기기 ID, 리스너 연결 상태, 수신·전송
성공·실패 카운터와 재전송 대기 건수를 서버에 보고합니다.

개발 환경별 서버 주소:

- USB 연결 실제 기기: `adb reverse tcp:8080 tcp:8080` 실행 후
  기본값 `http://127.0.0.1:8080`
- Android 에뮬레이터: `http://10.0.2.2:8080`
- 같은 Wi-Fi의 실제 기기: `http://<Mac의-LAN-IP>:8080`

로컬 HTTP는 debug 빌드에서만 허용한다. release 빌드는 HTTPS 서버 주소가
필요하다.

## 수집 payload

주요 필드:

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

`hasContentIntent=true`는 알림을 눌렀을 때 열 동작이 있다는 뜻일 뿐, 원문 URL을 확보했다는 뜻은 아니다.

## 기술 검증 완료 조건

- 실제 공지 알림 10건 이상 수집
- 카페명과 작성자명이 어떤 필드에 포함되는지 확인
- 제목이 잘리지 않는지 확인
- URL 또는 게시글 ID가 포함되는지 확인
- 동일 공지의 중복 알림 여부 확인
- 묶음 알림 형태 확인
- 화면이 꺼진 상태와 기기 재부팅 뒤에도 수신되는지 확인

## 다음 구현

1. 실제 payload에 맞춘 게시글 제목 추출 규칙
2. Room 기반 미전송 queue
3. HTTPS 운영 주소
4. 기기별 인증 및 요청 서명
5. WorkManager 재시도
6. 서버 수신 ID 저장
7. 마지막 성공 전송 시각과 대기 건수 표시
