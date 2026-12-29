# StelLine Server

이 문서는 현재 모노레포의 `apps/backend` 구현을 기준으로 합니다.

네이버 카페 공지를 수집하고 PostgreSQL에 타임라인 초안을 저장하는 Spring Boot 서버입니다. 애플리케이션명과 Gradle 프로젝트명은 `stelline-server`입니다.

## 알림 처리

- 분석 워커가 활성화되어 있고 알림의 카페명이 설정과 일치하면 작업을 분석 큐에 등록합니다. 워커는 게시판에서 정규화된 제목이 정확히 일치하는 게시글을 우선 매칭하고, 말줄임표(`...`)로 잘린 알림은 접두사 일치도 허용하며, 단일하고 모호하지 않은 후보일 때만 분석을 진행합니다. 설정은 [카페 알림 로컬 분석](#카페-알림-로컬-분석)을 참고합니다.
- 그 외에는 네이버 공개 검색 결과에서 대상 카페의 게시글 중 정규화된 제목이 정확히 일치하는 글을 우선 선택하고, 말줄임표로 잘린 알림은 접두사 일치 후보도 허용합니다. 검색 fallback은 일치 후보 중 첫 번째 글을 선택합니다. 게시글 번호로 중복을 확인하고, 공지 목록에 같은 번호가 있으면 작성자와 게시 시각 등의 정보를 보강해 초안을 저장하며, 일치하는 글이 없으면 저장하지 않습니다.

## 일정 처리 파이프라인

```mermaid
flowchart TD
    A["네이버 카페 새 공지 알림<br/>(Android AlertApp)"] --> B{"워커 활성화 및 카페명 일치?"}
    B -->|Yes| C["DB 분석 큐 등록"]
    C --> D["게시판에서 원문 식별"]
    D --> E["제목 기반 초안 저장<br/>(DRAFT)"]
    E --> F["상세 조회 및 LLM 분석"]
    F -->|성공 · 유효한 일정| G["일정 초안 갱신·추가<br/>(DRAFT)"]
    F -->|유효한 일정 없음| H["관리자 검수<br/>(/admin)"]
    E -.->|제목 초안 검수 가능| H
    F -->|조회 실패| R["미완료 작업 재처리<br/>(backoff 재시도)"] --> D
    B -->|No| S["네이버 공개 검색"]
    S -->|일치하는 게시글 있음| T["검색 기반 초안 저장<br/>(DRAFT)"]
    T --> H
    S -->|일치하는 게시글 없음| U["저장하지 않음"]
    G --> H
    H -->|승인| P["공개 타임라인 게시<br/>(PUBLISHED)"]
    H -->|반려| J["비공개 처리<br/>(REJECTED)"]
    P -->|철회| J
    J -->|재게시| P
```

## 준비

NAVER Cloud Platform의 NAVER API HUB 애플리케이션에서 검색 API를 사용할 수
있도록 설정하고 클라이언트 ID와 시크릿을 `apps/backend/.env`에 입력합니다.

```dotenv
NAVER_CLIENT_ID=발급받은-클라이언트-ID
NAVER_CLIENT_SECRET=발급받은-클라이언트-시크릿
NAVER_TARGET_CAFE_URL=https://cafe.naver.com/your-cafe-id
DB_URL=jdbc:postgresql://localhost:5432/stelline
DB_USERNAME=stelline
DB_PASSWORD=변경할-비밀번호
ADMIN_PASSWORD_HASH=생성한-BCrypt-비밀번호-해시
```

`ADMIN_PASSWORD_HASH`에는 평문 비밀번호가 아니라 BCrypt 해시를 넣습니다. 예를 들어
`htpasswd -bnBC 10 "" '변경할-관리자-비밀번호' | tr -d ':\n'` 또는 Spring Security의
`BCryptPasswordEncoder`로 해시를 생성할 수 있습니다. 서버는 시작할 때 이 파일을
자동으로 읽습니다. `.env`는 Git 추적에서 제외되므로 인증값을 저장소에 커밋하지 않습니다.

## PostgreSQL 실행

Docker Compose로 PostgreSQL 17과 영속 볼륨을 실행합니다.

```shell
cd apps/backend
docker compose up -d postgres
docker compose ps
```

데이터는 `backend_stelline-postgres-data` 볼륨에 저장되므로 컨테이너를 다시
만들어도 유지됩니다. 서버 시작 시 Flyway가 다음 주요 테이블을 생성합니다.

- `notice`: 생성 시퀀스 `id`를 PK로 사용하고 `(source_cafe_id, source_article_id)` 유니크 키로 게시글을 식별하며, 원문 제목·링크·설명 등 메타데이터를 보관합니다.
- `timeline_event`: 공개 제목, 분류, 시작/종료 시각, 상태(`DRAFT`/`PUBLISHED`/`REJECTED` 등), `published_at`, 버전을 보관합니다.
- `cafe_analysis_job`: 카페 알림 분석 작업과 처리 상태를 보관합니다.
- `cafe_analysis_result`: 초기 마이그레이션에서 만들어진 레거시 테이블로, 현재 애플리케이션 코드에서는 사용하지 않습니다.
- `collector_device_heartbeat`: AlertApp 기기별 리스너 상태와 heartbeat를 보관합니다.
- `visitor_log`: 해시 기반 방문 기록을 보관합니다.
- `visitor_daily_unique`: 일별 고유 방문자 기록을 보관합니다.
- `visitor_daily_summary`: 일별 조회수·고유 방문자·봇 조회수 요약을 보관합니다.

공지 하나에서 일정이 여러 개 나올 수 있으므로 `notice`와 `timeline_event`를 분리했습니다.

### 기존 공지 일회성 백필

스텔라이브 카페의 공지사항 메뉴(`cafeId=29424353`, `menuId=130`)를 페이지
단위로 읽어 기존 글을 `DRAFT`로 저장합니다. 페이지를 순회하며 최대 1,000페이지까지
처리하고, 빈 페이지나 페이지 크기보다 적은 결과를 받으면 조기에 중단합니다.

```shell
./gradlew backfillNotices
```

명령은 `notice`의 복합 유니크 키 `(source_cafe_id, source_article_id)`를 기준으로
멱등하게 동작합니다(`notice.id`가 PK). 이미 저장된 글은 기존 일정을 보존하면서
원문 URL·제목·설명·작성자·게시 시각만 최신 목록 데이터로 갱신합니다. 백필은
일회성 명령이며 서버가 주기적으로 카페를 조회하지 않습니다.

카페 화면이 사용하는 공개 목록 API는 정식 외부 API 계약이 아니므로 네이버
카페 화면 구조가 변경되면 `stelline.naver-board.api-url`과 응답 DTO를 함께
수정해야 할 수 있습니다.

### 공지 전문 일회성 백필

목록 요약만 저장된 공지에 대해 공개 게시글 상세 API에서 본문을 가져와
`notice.source_body`에 저장할 수 있습니다.

```shell
./gradlew backfillNoticeBodies
```

이미 전문이 있는 공지는 건너뛰며, 일부 게시글이 조회되지 않아도 나머지
게시글을 계속 처리합니다. 전문 백필은 LLM 분석과 분리된 일회성 작업입니다.
LLM 분석은 상세 조회가 성공하면 제목·게시 시각(`sourcePublishedAt`)과 추출 가능한
본문 텍스트를 입력으로 사용합니다. 이미지 위주 게시글처럼 본문이 비어 있어도
제목과 게시 시각으로 분석하며, 상세 조회 자체가 실패한 경우에만 작업을 실패
처리하고 backoff로 재시도합니다.

## 서버 실행

Java 21이 필요합니다.

```shell
cd apps/backend
./gradlew bootRun
```

헬스 체크:

```shell
curl http://localhost:8080/actuator/health
```

관리자 로그인(세션 쿠키를 `cookies.txt`에 저장):

```shell
curl -c cookies.txt 'http://localhost:8080/api/v1/admin/auth/login' \
  --header 'Content-Type: application/json' \
  --data '{"password":"관리자-비밀번호"}'
```

제목 검색:

```shell
curl -b cookies.txt --get 'http://localhost:8080/api/v1/naver/cafe-articles/exact-match' \
  --data-urlencode 'title=게시글 제목'
```

Android 알림 수신 및 검색 트리거(`COLLECTOR_API_TOKEN`을 설정한 경우 `Authorization: Bearer <COLLECTOR_API_TOKEN>` 헤더를 함께 보냅니다):

```shell
curl 'http://localhost:8080/api/v1/notifications/naver-cafe' \
  --header 'Content-Type: application/json' \
  --header 'Authorization: Bearer <COLLECTOR_API_TOKEN>' \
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

이 절의 응답 예시는 공개 검색 경로를 기준으로 합니다. 분석 큐에 등록된 알림은 응답의 `searchResult`와 `storedArticle`이 모두 `null`이며, 워커가 이후에 초안을 저장합니다.

실제 네이버 카페 알림은 `title`에 카페명, `text` 또는 `bigText`에
`작성자님의 새글: 게시글 제목` 형식이 들어옵니다. 서버는 이 형식에서 게시글
제목을 추출해 기존 제목 검색 서비스에 전달합니다. 응답의
`searchResult.exactMatch`에서 정확히 일치한 게시글을 확인할 수 있습니다.
저장 결과는 `storedArticle`에 반환됩니다. `newlyCreated=false`면 같은 게시글
번호가 이미 저장되어 있다는 뜻입니다. 제목을 추출할 수 없는 알림은 네이버 API를
호출하지 않고 `400`을 반환합니다.

일치한 글이 있으면 `exactMatch`에 링크가 포함됩니다.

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

검색은 성공했지만 정확히 일치하는 글이 없으면 `exactMatch`는 `null`입니다.
인증값이 없으면 `503`, 네이버 API 호출이 실패하면 `502`, 제목이 비어 있거나
200자를 초과하면 `400`을 반환합니다.

## 초안 확인과 승인

관리자 타임라인 목록은 기본적으로 `status=DRAFT`, `page=0`, `size=10`으로
조회하며 페이지네이션 응답을 반환합니다. 게시됨·반려 목록은 쿼리 파라미터로
조회합니다.

```shell
curl -b cookies.txt 'http://localhost:8080/api/v1/admin/timeline-events'
curl -b cookies.txt 'http://localhost:8080/api/v1/admin/timeline-events?status=PUBLISHED'
curl -b cookies.txt 'http://localhost:8080/api/v1/admin/timeline-events?status=REJECTED'
```

일정 수정은 기존 상태를 유지합니다. 요청에는 조회 응답의 `version`을
그대로 보냅니다. API의 `startsAt`과 `endsAt`은 시간대 오프셋이 포함된 ISO
시각을 받으며, 종료일이 없으면 `endsAt`에 `null`을 보냅니다. 관리자 화면에서는
날짜와 시간을 따로 입력하며, 연월일만 입력하면 `Asia/Seoul`(KST) 자정(`00:00`)으로
변환해 전송합니다.

```shell
curl -b cookies.txt 'http://localhost:8080/api/v1/admin/timeline-events/1' \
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

승인 요청에서는 관리자가 검수한 기간과 분류를 보냅니다. 종료일이 없으면 `endsAt`을 생략할 수 있습니다.

```shell
curl -b cookies.txt 'http://localhost:8080/api/v1/admin/timeline-events/1/publish' \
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

승인하면 상태가 `DRAFT`에서 `PUBLISHED`로 바뀝니다. `version`은 다른 관리자
변경을 덮어쓰지 않기 위한 값이며, 초안 조회 응답의 값을 그대로 보내야 합니다.

초안을 반려하거나 이미 게시된 일정을 내리려면 다음 요청을 보냅니다. 상태가
`REJECTED`로 바뀌고 공개 목록에서 제외됩니다.

```shell
curl -b cookies.txt 'http://localhost:8080/api/v1/admin/timeline-events/1/reject' \
  --request POST \
  --header 'Content-Type: application/json' \
  --data '{"version":1}'
```

수동 검수는 원문에 기록됩니다. 같은 원문을 분석하는 작업이 늦게 끝나더라도
검수한 일정과 별도로 초안을 다시 만들지 않습니다.

공개 API는 `PUBLISHED` 일정만 반환합니다.

```shell
curl --get 'http://localhost:8080/api/v1/timeline-events' \
  --data-urlencode 'from=2026-08-01T00:00:00+09:00' \
  --data-urlencode 'to=2026-08-31T23:59:59+09:00'
```

관리자 API는 Spring Security 세션 로그인(BCrypt 비밀번호 해시)으로 보호됩니다.
세션 쿠키는 `HttpOnly`, `SameSite=Lax`를 사용하며, `Secure` 속성은
`SESSION_COOKIE_SECURE` 환경 변수(기본 `false`)로 제어합니다.
수집기 알림·하트비트 엔드포인트는 `COLLECTOR_API_TOKEN` Bearer 토큰 인증을
사용합니다. 운영 Compose(`infra/compose.prod.yml`)는 토큰이 비어 있으면 기동 시
즉시 실패합니다.

## 방문자 집계

- 공개 타임라인은 `POST /api/v1/visits`로 방문을 기록합니다. 서버는 원문 IP 대신
  `VISITOR_HASH_SALT`와 방문 날짜를 섞은 SHA-256 해시로 방문자를 구분합니다.
- 일별 조회수·고유 방문자·봇 조회수 요약과 해시 기반 고유 방문 기록을 저장하며,
  `VISITOR_RETENTION_DAYS`(기본 90일)보다 오래된 로그는 매일 04:00
  (`VISITOR_TIMEZONE`, 기본 `Asia/Seoul`)에 정리합니다.
- 집계 지표는 `stelline.visitor.*` 이름으로 `/actuator/prometheus`에 노출되며,
  Prometheus·Grafana 대시보드에서 조회합니다.

## 검증

```shell
./gradlew test
./gradlew build
```

통합 테스트는 H2(`MODE=PostgreSQL`)와 모의 응답을 사용하므로 외부 네이버
인증이나 PostgreSQL 없이 실행할 수 있습니다. 테스트는 다음을 검증합니다.

- 대상 카페 결과만 선택
- HTML 및 공백을 정규화한 정확한 제목 비교
- 다른 카페의 같은 제목 제외
- 유사 제목을 정확한 일치로 오인하지 않음
- 검색 결과 없음, 인증값 없음, 잘못된 요청 처리
- 동일 게시글의 중복 초안 방지
- 초안은 공개 API에서 제외되고 승인 후에만 기간 조회에 포함
- 알림 제목 추출 형식과 추출 불가 알림 처리
- 관리자 세션 인증과 보호된 관리자 API 접근 제어
- 수집기 Bearer 토큰 인증과 기기 heartbeat 저장·조회
- LLM 분석 워커의 작업 처리·재시도·초안 저장 흐름
- 방문자 해시 기록·일별 집계·보존 정리 통합 동작

## 카페 알림 로컬 분석

설정한 운영 카페와 테스트 카페의 Android 알림은 분석 큐로 들어갑니다. 워커는
게시판에서 정규화된 제목이 정확히 일치하는 글을 우선 찾고, 알림 제목이 말줄임표로
잘린 경우에는 접두사 일치 후보도 허용합니다. 작성자와 게시 시각 범위를 함께
확인하며, 후보가 단일하고 모호하지 않을 때만 원문을 식별합니다. 원문을 식별하면
먼저 제목 기반 초안을 저장하고, 상세 조회와 LLM 분석을 진행합니다.

LLM은 제목, 게시 시각, 추출 가능한 본문 텍스트를 입력으로 받습니다. 이미지
위주 게시글처럼 본문이 비어 있으면 제목과 게시 시각으로 분석합니다. Ollama가
추출한 기간·분류와 원문의 날짜 근거가 유효하면 초안을 갱신하거나 추가하고, 유효한
일정이 없으면 제목 초안을 관리자 검수 대기 상태로 남깁니다. 제목 초안 역시 관리자
검수가 가능합니다. 상세 조회 자체가 실패하면 작업을 완료하지 않고 backoff로
재시도합니다. 테스트 카페 일정은 관리자 화면에서 볼 수 있으며 공개 타임라인에
게시할 수 없습니다.

운영 서버 백엔드에 다음 환경 변수를 설정합니다. 운영 카페 번호와 공지 메뉴는
`stelline.naver-board`에서 가져옵니다.

```dotenv
CAFE_ANALYSIS_WORKER_ENABLED=true
CAFE_ANALYSIS_CAFE_NAME=테스트_카페_표시명
CAFE_ANALYSIS_CAFE_ID=테스트_카페_ID
CAFE_ANALYSIS_PRODUCTION_CAFE_NAME=운영_카페_표시명
CAFE_ANALYSIS_LLM_URL=http://ollama:11434/api/chat
CAFE_ANALYSIS_MODEL=설치한_모델
```

### 로그인 권한이 필요한 본문

공개 상세 조회가 401 또는 403이면, `CAFE_ARTICLE_BROWSER_URL`과
`CAFE_ARTICLE_BROWSER_TOKEN`이 설정된 서버는 로그인한 Chromium 프로필을
통해 동일한 카페 ID와 글 번호로 다시 조회합니다. 운영 서버의
`apps/backend/ops/naver_browser_reader.py`는 `CAFE_ARTICLE_BROWSER_BIND`로 지정한 주소에
바인딩하며(운영 Docker 환경에서는 `.env.example`처럼 Docker 브리지 주소 사용을 권장),
고정 카페 ID 목록과 토큰을 확인합니다. 브라우저의 디버깅 포트는 운영 서버의 루프백에 두고,
로그인 화면이 필요할 때 SSH 터널로 접근합니다. 로그인 세션은 해당 Chromium
프로필에 보관됩니다.

## 한계

- 네이버 검색 색인에 아직 반영되지 않았거나 공개 검색에서 제외된 글은 찾지
  못할 수 있습니다.
- 현재 제목 추출 규칙은 실기기에서 확인한
  `작성자님의 새글: 게시글 제목` 형식을 기준으로 합니다. 네이버 앱의 알림 문구가
  바뀌면 추출 규칙을 함께 조정해야 합니다.
- `exactMatch: null`은 해당 게시글이 존재하지 않는다는 증거가 아닙니다.
- 작성자 검증은 Android 알림 수집 단계에서 해야 합니다.
- 알림 수신 API는 공유 컬렉터 토큰으로 인증하며, 기기별 인증과 요청 서명은 아직 구현하지 않았습니다.
- 검색 API 호출량 제한과 운영 정책을 따라야 합니다.
- 검색 누락 시 네이버 카페 앱의 공유 버튼을 자동 조작하는 대체 경로는 아직
  구현하지 않았습니다.
