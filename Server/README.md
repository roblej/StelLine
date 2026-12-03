# StelLine Server

Android 알림에서 추출한 게시글 제목으로 스텔라이브 네이버 카페의 공개 검색
결과를 조회하고, 카페 URL과 정규화된 제목이 모두 같은 글을 찾은 뒤 검수용
타임라인 초안을 PostgreSQL에 저장하는 Spring Boot 서버다. 애플리케이션명과
Gradle 프로젝트명은 `stelline-server`다.

## 동작 범위

1. Android 앱이 알림 작성자가 `스텔라이브`인지 확인한다.
2. Android 앱이 수집 payload를 서버의 알림 수신 API로 전달한다.
3. 서버가 네이버 카페글 검색 API를 최신순으로 최대 100건 조회한다.
4. `.env`의 `NAVER_TARGET_CAFE_URL`에 설정한 카페 결과만 남긴다.
5. HTML 강조 태그, HTML 엔티티, 유니코드 형식, 연속 공백을 정리한 제목이
   정확히 일치하면 `exactMatch`로 반환한다.
6. 원문 링크에서 게시글 번호를 추출하고, 처음 발견한 글이면 `notice`와
   `timeline_event(DRAFT)`를 저장한다.
7. 이미 저장된 게시글 번호면 기존 초안을 반환하고 새 행을 만들지 않는다.
8. 공지사항 메뉴에서 같은 게시글 번호를 찾아 작성자·게시 시각·요약문을
   보강한다. 메뉴 조회가 실패해도 검색 결과만으로 초안 저장은 계속한다.

네이버 공개 검색 응답에는 작성자 정보가 없으므로 서버는 작성자가
`스텔라이브`인지 검증하지 않는다.

## 준비

NAVER Cloud Platform의 NAVER API HUB 애플리케이션에서 검색 API를 사용할 수
있도록 설정하고 클라이언트 ID와 시크릿을 `Server/.env`에 입력한다.

```dotenv
NAVER_CLIENT_ID=발급받은-클라이언트-ID
NAVER_CLIENT_SECRET=발급받은-클라이언트-시크릿
NAVER_TARGET_CAFE_URL=https://cafe.naver.com/your-cafe-id
DB_URL=jdbc:postgresql://localhost:5432/stelline
DB_USERNAME=stelline
DB_PASSWORD=변경할-비밀번호
```

서버는 시작할 때 이 파일을 자동으로 읽는다. `.env`는 Git 추적에서 제외되므로
인증값을 저장소에 커밋하지 않는다.

## PostgreSQL 실행

Docker Compose로 PostgreSQL 17과 영속 볼륨을 실행한다.

```shell
cd Server
docker compose up -d postgres
docker compose ps
```

데이터는 `server_stelline-postgres-data` 볼륨에 저장되므로 컨테이너를 다시
만들어도 유지된다. 서버 시작 시 Flyway가 다음 테이블을 생성한다.

 - `notice`: 네이버 게시글 번호를 PK로 사용하고 원문 제목·링크·검색 설명을 보관
- `timeline_event`: 공개 제목, 분류, 시작/종료 시각, 상태와 승인 정보를 보관

공지 하나에서 일정이 여러 개 나올 수 있으므로 두 테이블을 분리했다.

### 기존 공지 일회성 백필

스텔라이브 카페의 공지사항 메뉴(`cafeId=29424353`, `menuId=130`)를 페이지
단위로 읽어 기존 글을 모두 `DRAFT`로 저장한다.

```shell
./gradlew backfillNotices
```

명령은 게시글 번호 PK를 기준으로 멱등하게 동작한다. 이미 저장된 글은 새 행을
만들지 않고 작성자·게시 시각·요약문만 최신 목록 데이터로 보강한다. 백필은
일회성 명령이며 서버가 주기적으로 카페를 조회하지 않는다.

카페 화면이 사용하는 공개 목록 API는 정식 외부 API 계약이 아니므로 네이버
카페 화면 구조가 변경되면 `stelline.naver-board.api-url`과 응답 DTO를 함께
수정해야 할 수 있다.

### 공지 전문 일회성 백필

목록 요약만 저장된 공지에 대해 공개 게시글 상세 API에서 본문을 가져와
`notice.source_body`에 저장할 수 있다.

```shell
./gradlew backfillNoticeBodies
```

이미 전문이 있는 공지는 건너뛰며, 일부 게시글이 조회되지 않아도 나머지
게시글을 계속 처리한다. 전문 백필은 LLM 분석과 분리된 일회성 작업이다.
분석 입력은 `source_body`를 우선 사용하고, 전문을 확보하지 못한 글은
목록 API의 `source_description`을 fallback으로 사용한다. 목록 설명은 최대
300자이거나 비어 있을 수 있으므로 모든 글의 전문을 대체하지는 않는다.

## 서버 실행

Java 21이 필요하다.

```shell
cd Server
./gradlew bootRun
```

헬스 체크:

```shell
curl http://localhost:8080/actuator/health
```

제목 검색:

```shell
curl --get 'http://localhost:8080/api/v1/naver/cafe-articles/exact-match' \
  --data-urlencode 'title=게시글 제목'
```

Android 알림 수신 및 검색 트리거:

```shell
curl 'http://localhost:8080/api/v1/notifications/naver-cafe' \
  --header 'Content-Type: application/json' \
  --data '{
    "schemaVersion": 1,
    "sourcePackage": "com.nhn.android.navercafe",
    "title": "테스트 카페",
    "text": "테스트작성자님의 새글: 게시글 제목",
    "bigText": "테스트작성자님의 새글: 게시글 제목",
    "textLines": [],
    "payloadHash": "6f86d081884c7d659a2feaa0c55ad015a3f85e8c0e3038a6cbaa4e0c04a2d9a7",
    "postedAtEpochMillis": 1785052800000,
    "receivedAtEpochMillis": 1785052801000
  }'
```

실제 네이버 카페 알림은 `title`에 카페명, `text` 또는 `bigText`에
`작성자님의 새글: 게시글 제목` 형식이 들어온다. 서버는 이 형식에서 게시글
제목을 추출해 기존 제목 검색 서비스에 전달한다. 응답의
`searchResult.exactMatch`에서 정확히 일치한 게시글을 확인할 수 있다.
저장 결과는 `storedArticle`에 반환된다. `newlyCreated=false`면 같은 게시글
번호가 이미 저장되어 있다는 뜻이다. 제목을 추출할 수 없는 알림은 네이버 API를
호출하지 않고 `400`을 반환한다.

일치한 글이 있으면 `exactMatch`에 링크가 포함된다.

```json
{
  "payloadHash": "6f86d081884c7d659a2feaa0c55ad015a3f85e8c0e3038a6cbaa4e0c04a2d9a7",
  "searchResult": {
    "queryTitle": "게시글 제목",
    "normalizedQueryTitle": "게시글 제목",
    "targetCafeUrl": "https://cafe.naver.com/your-cafe-id",
    "exactMatch": {
      "title": "게시글 제목",
      "link": "https://cafe.naver.com/your-cafe-id/123456",
      "description": "검색 결과 설명",
      "cafeName": "테스트 카페",
      "cafeUrl": "https://cafe.naver.com/your-cafe-id",
      "exactTitleMatch": true
    },
    "candidates": [],
    "searchedAt": "2026-07-26T08:00:00Z"
  },
  "storedArticle": {
    "articleId": 123456,
    "timelineEventId": 1,
    "status": "DRAFT",
    "newlyCreated": true
  }
}
```

검색은 성공했지만 정확히 일치하는 글이 없으면 `exactMatch`는 `null`이다.
인증값이 없으면 `503`, 네이버 API 호출이 실패하면 `502`, 제목이 비어 있거나
200자를 초과하면 `400`을 반환한다.

## 초안 확인과 승인

관리자 타임라인 목록(초안·게시됨 포함):

```shell
curl 'http://localhost:8080/api/v1/admin/timeline-events'
```

관리자 화면에서 초안과 게시된 일정을 수정할 수 있다. 요청에는 조회 응답의
`version`을 그대로 보내야 하며, 게시된 일정은 게시 상태를 유지하고 초안은
초안 상태를 유지한다.

```shell
curl 'http://localhost:8080/api/v1/admin/timeline-events/1' \
  --request PUT \
  --header 'Content-Type: application/json' \
  --data '{
    "displayTitle": "수정된 타임라인",
    "description": "관리자가 수정한 설명",
    "category": "ANNOUNCEMENT",
    "startsAt": "2026-08-01T12:00:00+09:00",
    "endsAt": null,
    "allDay": false,
    "location": null,
    "salesChannel": null,
    "version": 0
  }'
```

검색 API만으로는 기간과 분류를 알 수 없으므로 승인 요청에서 관리자가 직접
확인한 값을 보낸다. `endsAt`은 종료 시각이 불명확하면 생략할 수 있다.

```shell
curl 'http://localhost:8080/api/v1/admin/timeline-events/1/publish' \
  --request POST \
  --header 'Content-Type: application/json' \
  --data '{
    "displayTitle": "여름 팝업 스토어",
    "description": "관리자가 원문과 대조한 설명",
    "category": "OFFLINE_EVENT",
    "startsAt": "2026-08-01T12:00:00+09:00",
    "endsAt": "2026-08-14T23:59:00+09:00",
    "allDay": false,
    "location": "서울",
    "salesChannel": null,
    "version": 0
  }'
```

승인하면 상태가 `DRAFT`에서 `PUBLISHED`로 바뀐다. `version`은 다른 관리자
변경을 덮어쓰지 않기 위한 값이며, 초안 조회 응답의 값을 그대로 보내야 한다.

공개 API는 `PUBLISHED` 일정만 반환한다.

```shell
curl --get 'http://localhost:8080/api/v1/timeline-events' \
  --data-urlencode 'from=2026-08-01T00:00:00+09:00' \
  --data-urlencode 'to=2026-08-31T23:59:59+09:00'
```

관리자 API 인증은 아직 추가하지 않았으므로 외부에 서버를 공개하기 전에
Spring Security 구성이 필요하다.

## 검증

```shell
./gradlew test
./gradlew build
```

테스트는 실제 네이버 인증값 없이 모의 응답으로 다음을 검증한다.

- 대상 카페 결과만 선택
- HTML 및 공백을 정규화한 정확한 제목 비교
- 다른 카페의 같은 제목 제외
- 유사 제목을 정확한 일치로 오인하지 않음
- 검색 결과 없음, 인증값 없음, 잘못된 요청 처리
- 동일 게시글의 중복 초안 방지
- 초안은 공개 API에서 제외되고 승인 후에만 기간 조회에 포함

## 한계

- 네이버 검색 색인에 아직 반영되지 않았거나 공개 검색에서 제외된 글은 찾지
  못할 수 있다.
- 현재 제목 추출 규칙은 실기기에서 확인한
  `작성자님의 새글: 게시글 제목` 형식을 기준으로 한다. 네이버 앱의 알림 문구가
  바뀌면 추출 규칙을 함께 조정해야 한다.
- `exactMatch: null`은 해당 게시글이 존재하지 않는다는 증거가 아니다.
- 작성자 검증은 Android 알림 수집 단계에서 해야 한다.
- 알림 수신 API의 기기 인증과 요청 서명은 아직 구현하지 않았다.
- 검색 API 호출량 제한과 운영 정책을 따라야 한다.
- 검색 누락 시 네이버 카페 앱의 공유 버튼을 자동 조작하는 대체 경로는 아직
  구현하지 않았다.

## 카페 알림 로컬 분석

분석 워커는 설정한 카페의 알림을 DB 작업 큐에 넣는다. 최근 게시판에서 제목,
작성자, 게시 시각이 알림과 일치하는 글이 하나일 때 그 글의 전문을 조회한다.
전문을 확보한 경우 Ollama의 `/api/chat`에서 분석해 결과를 저장하고 맥북으로
전송한다. 전문을 읽을 수 없으면 작업을 큐에 두고 재시도한다. 전송에 실패하면
저장한 결과로 재시도한다. 나머지 알림은 기존 공지 초안 경로로 처리된다.

m8 백엔드에 다음 환경 변수를 설정한다.

```dotenv
CAFE_ANALYSIS_WORKER_ENABLED=true
CAFE_ANALYSIS_CAFE_NAME=카페_표시명
CAFE_ANALYSIS_CAFE_URL=https://cafe.naver.com/카페_주소
CAFE_ANALYSIS_CAFE_ID=숫자_카페_ID
CAFE_ANALYSIS_LLM_URL=http://ollama:11434/api/chat
CAFE_ANALYSIS_MODEL=설치한_모델
CAFE_ANALYSIS_RESULT_URL=http://맥북_사설_주소:8082/api/v1/cafe-analysis/results
CAFE_ANALYSIS_TOKEN=공유_토큰
```

맥북 백엔드는 `CAFE_ANALYSIS_RECEIVER_ENABLED=true`와 같은
`CAFE_ANALYSIS_TOKEN`으로 실행한다. 결과는 로컬 DB에 저장되고, 같은 토큰으로
`GET /api/v1/cafe-analysis/results/{payloadHash}`에서 조회할 수 있다.
전송 경로는 두 기기 사이의 사설 네트워크를 사용한다.

### 로그인 권한이 필요한 본문

공개 상세 조회가 401 또는 403이면, `CAFE_ARTICLE_BROWSER_URL`과
`CAFE_ARTICLE_BROWSER_TOKEN`이 설정된 서버는 로그인한 Chromium 프로필을
통해 동일한 카페 ID와 글 번호로 다시 조회한다. m8의
`ops/naver_browser_reader.py`는 지정한 Docker 브리지에만 바인딩하고 고정
카페 ID 목록과 토큰을 확인한다. 브라우저의 디버깅 포트는 m8의 루프백에 두고,
로그인 화면이 필요할 때 SSH 터널로 접근한다. 로그인 세션은 해당 Chromium
프로필에 보관된다.
