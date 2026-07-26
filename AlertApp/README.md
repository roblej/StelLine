# StelLine AlertApp

네이버 카페 앱의 새 알림을 Android에서 이벤트 기반으로 감지하는 기술 검증용 앱이다.

현재 버전은 서버로 전송하지 않는다. 먼저 실제 네이버 카페 알림 payload를 확인해 서버 DTO와 필터 규칙을 확정하는 것이 목적이다.

## 현재 기능

- Android 알림 접근 권한 상태 확인
- 시스템 알림 접근 설정 화면 이동
- 네이버 카페 앱 package allowlist
- 카페명·작성자명 키워드 필터
- 묶음 알림 여부를 `isGroupSummary`로 기록
- 허용된 알림 필드를 JSONL로 앱 내부 저장소에 저장
- 최근 100건 목록 및 JSON 상세 보기
- 서버 중복 제거 후보인 `payloadHash` 생성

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
cd AlertApp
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
5. 실제 네이버 카페 공지 알림을 받은 뒤 수집된 JSON을 확인한다.
6. 알림 필드가 확인되면 카페명·작성자명 키워드를 입력해 필터를 좁힌다.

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
- `payloadHash`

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

payload 검증 뒤 아래 기능을 추가한다.

1. Room 기반 미전송 queue
2. HTTPS webhook
3. 기기별 인증 및 요청 서명
4. WorkManager 재시도
5. 서버 수신 ID 저장
6. 마지막 성공 전송 시각과 대기 건수 표시
