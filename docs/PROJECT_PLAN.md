# StelLine 프로젝트 기획서

> 이 문서는 프로젝트 착수 시점의 초기 기획 문서이며, 현재 구현과 세부 내용이 다를 수 있습니다.

> 스텔라이브의 굿즈 판매, 오프라인 행사 등 기간성 공지를 한눈에 보여 주는 비공식 타임라인 서비스

- 문서 버전: v0.1
- 작성일: 2026-07-26
- 프로젝트 가칭: **StelLine**
- 기준 시간대: `Asia/Seoul`

---

## 1. 프로젝트 한 줄 설명

네이버 카페 앱의 새 공지 알림을 Android 기기가 감지하고, 서버와 LLM이 공지 내용을 구조화된 초안으로 만든 뒤, 관리자가 검수·승인한 일정만 공개 타임라인에 노출하는 서비스다.

## 2. 해결하려는 문제

스텔라이브의 일정성 정보는 네이버 카페 공지에 흩어져 있다.

- 굿즈의 예약 판매 시작일과 종료일
- 팝업 스토어, 콜라보 카페 등 오프라인 행사 기간
- 티켓 예매, 응모, 당첨자 발표 기간
- 온라인 이벤트나 방송 일정
- 한 공지 안에 함께 포함된 여러 개의 기간

팬이 모든 공지를 직접 열어 보지 않고도 현재 진행 중인 일정, 곧 시작할 일정, 곧 끝날 일정을 시간 순서로 확인할 수 있게 한다.

## 3. 핵심 원칙

1. **네이버 카페를 주기적으로 크롤링하지 않는다.**
2. 네이버 카페 앱이 이미 받은 알림을 이벤트 신호로 사용한다.
3. LLM 결과를 바로 공개하지 않고 반드시 관리자 검수를 거친다.
4. 원문 링크와 근거 문구를 남겨 사용자가 일정을 확인할 수 있게 한다.
5. 공지 하나에서 일정 여러 개를 추출할 수 있게 설계한다.
6. 시작일·종료일이 불명확한 정보는 LLM이 추측해서 공개하지 않는다.
7. 팬 서비스임을 명시하고 공식 서비스로 오인될 표현은 사용하지 않는다.

## 4. 대상 사용자

### 일반 사용자

- 현재 진행 중인 굿즈와 행사를 빠르게 보고 싶은 팬
- 마감이 임박한 판매·응모 일정을 놓치고 싶지 않은 팬
- 특정 멤버나 일정 분류만 골라 보고 싶은 팬

### 관리자

- 알림으로 수집된 새 공지를 확인한다.
- LLM이 만든 초안을 원문과 비교한다.
- 제목, 분류, 기간, 멤버, 링크 등을 수정한다.
- 초안을 승인·반려·보류한다.
- 이미 게시된 일정의 변경 이력을 관리한다.

## 5. 전체 처리 흐름

```mermaid
flowchart LR
    A[네이버 카페 앱 알림] --> B[Android 수집 앱]
    B -->|HTTPS Webhook| C[Spring Boot API]
    C --> D[수집함 저장 및 중복 제거]
    D --> E{공지 원문 확보 여부}
    E -->|확보| F[LLM 구조화 추출]
    E -->|미확보| G[관리자 원문 보완 대기]
    G --> F
    F --> H[관리자 초안 검수]
    H -->|승인| I[공개 타임라인]
    H -->|수정| H
    H -->|반려| J[비공개 보관]
```

상태 흐름은 다음과 같이 단순하게 유지한다.

```text
RECEIVED
  → NEEDS_SOURCE
  → EXTRACTING
  → REVIEW_REQUIRED
  → PUBLISHED

실패/예외 상태: DUPLICATE, EXTRACTION_FAILED, REJECTED, ARCHIVED
```

## 6. 알림 수집 방식 검토

### 결론: 남는 Android 기기 + 전용 수집 앱을 권장

Ubuntu 서버가 네이버 카페 앱의 푸시 알림을 직접 받는 방식은 권장하지 않는다.

| 후보 | 장점 | 문제 | 판단 |
|---|---|---|---|
| Ubuntu에서 네이버 푸시 직접 수신 | 서버 하나로 운영 | 네이버 카페 앱과 FCM 등록 토큰은 Android 앱 설치 환경에 묶여 있으며 공식 서버 수신 API가 없음 | 제외 |
| Ubuntu Android 에뮬레이터/컨테이너 | 물리 기기 불필요 | Google Play Services, 로그인 유지, 푸시 수신, 절전·업데이트 대응이 불안정 | 실험용만 |
| Tasker/MacroDroid 웹훅 | 빠른 PoC | 알림 필드 제어, 재시도, 인증, 중복 처리, 유지보수가 제한적 | 1차 검증용 |
| 전용 Android 앱 | 이벤트 기반, 세밀한 필터·재시도·보안 구현 가능 | 앱을 직접 개발·설치해야 함 | **최종 권장** |

Android의 `NotificationListenerService`는 새 알림이 게시될 때 시스템이 콜백을 호출하는 구조다. 따라서 네이버 서버를 계속 조회하지 않는다. 사용자가 기기 설정에서 알림 접근 권한을 직접 허용해야 한다.

### Android 앱이 수집할 데이터

- 알림을 보낸 앱의 package name
- 알림 제목: `EXTRA_TITLE`
- 본문: `EXTRA_TEXT`
- 확장 본문: `EXTRA_BIG_TEXT`
- 여러 줄 본문: `EXTRA_TEXT_LINES`
- 보조 문구: `EXTRA_SUB_TEXT`
- 알림 게시 시각
- Android 알림 key, tag, id
- 알림 channel id
- 기기 식별용 별칭
- 앱 버전
- 원본 extras의 허용된 문자열 필드

민감정보 유출을 막기 위해 네이버 카페와 관련된 알림만 allowlist로 통과시키고, 서버에는 필요한 문자열만 전송한다. 알림 extras 전체를 무조건 직렬화하지 않는다.

### 특정 카페·작성자 필터

1차 필터는 네이버 카페 앱 package name으로 제한한다. 그 뒤 카페명, 작성자명, 알림 channel, 제목·본문 패턴을 조합한다.

단, 네이버 카페 앱이 실제 알림에 어떤 값을 넣는지는 앱 버전과 알림 종류에 따라 달라질 수 있다. 개발 전에 실제 대상 알림 샘플을 최소 10건 수집해 다음을 확인해야 한다.

- package name
- 카페명이 포함되는 필드
- 작성자명이 포함되는 필드
- 공지 제목이 온전히 포함되는지
- 원문 URL 또는 게시글 ID가 extras에 포함되는지
- 같은 공지의 알림이 여러 번 오는지
- 묶음 알림과 개별 알림을 구분할 수 있는지

이 검증이 끝나기 전에는 특정 카페·특정 작성자를 100% 식별할 수 있다고 가정하지 않는다.

### 알림 감지와 원문 수집은 별개다

알림에서 공지 제목과 일부 문구를 읽는 것은 가능하지만, 공지 전문이나 원문 URL이 항상 포함된다는 보장은 없다. `contentIntent`는 알림을 눌렀을 때 네이버 앱 화면을 여는 동작이며, 수집 앱이 그 내부 URL을 안정적으로 꺼낼 수 있다는 뜻은 아니다.

따라서 다음 우선순위로 원문을 확보한다.

1. **알림 extras에 원문 URL/게시글 ID가 있는 경우**
   - 이벤트가 발생했을 때 해당 글 한 건만 확인한다.
   - 전체 공개 글에 한해 서버가 원문을 가져오는 방식을 별도 검증한다.
2. **알림 본문만으로 충분한 경우**
   - 알림 텍스트로 초안을 만들되 `sourceCompleteness=PARTIAL`로 표시한다.
   - 관리자가 원문과 반드시 대조한다.
3. **원문이 부족한 경우**
   - 수집함에 `NEEDS_SOURCE` 상태로 생성한다.
   - 관리자가 네이버 카페 앱의 공유 기능을 통해 URL/텍스트를 수집 앱으로 공유하거나, 관리자 화면에 원문을 붙여 넣는다.

회원 전용 글을 읽기 위해 네이버 계정 쿠키를 Ubuntu 서버에 저장하는 기능은 MVP에서 제외한다. 계정 보안, 로그인 만료, 약관 및 유지보수 위험이 크기 때문이다.

접근성 서비스로 네이버 앱 화면을 자동 조작해 본문을 복사하는 방식도 MVP에서 제외한다. UI 변경에 매우 취약하고 불필요하게 강한 권한을 요구한다.

### Android 전송 안정성

- HTTPS만 사용
- 기기별 API key 또는 공개키 기반 서명
- 요청 body에 timestamp, nonce, signature 포함
- 서버가 반환한 수집 ID를 기기에 저장
- 실패한 요청은 로컬 Room DB에 보관
- WorkManager로 지수 백오프 재시도
- 동일 알림의 중복 전송을 허용하고 서버에서 멱등 처리
- 마지막 성공 전송 시각과 대기 건수를 앱 화면에 표시

## 7. LLM 초안 생성

### LLM의 역할

LLM은 공지 내용을 요약문으로 자유 생성하는 것이 아니라, 정해진 JSON 스키마에 맞춰 일정 후보를 추출한다.

```json
{
  "noticeTitle": "원문 공지 제목",
  "sourceCompleteness": "FULL",
  "events": [
    {
      "displayTitle": "OOO 생일 굿즈 예약 판매",
      "category": "GOODS_SALE",
      "startsAt": "2026-08-01T12:00:00+09:00",
      "endsAt": "2026-08-14T23:59:00+09:00",
      "allDay": false,
      "participants": ["멤버명"],
      "location": null,
      "salesChannel": "온라인 스토어명",
      "confidence": 0.94,
      "evidence": [
        "판매 기간: 8월 1일 12:00 ~ 8월 14일 23:59"
      ],
      "warnings": []
    }
  ]
}
```

### 추출 규칙

- 한국 표준시(`Asia/Seoul`)로 정규화한다.
- 연도가 생략되면 공지 작성일을 근거로 후보를 만들되 경고를 남긴다.
- 시간 없이 날짜만 있으면 `allDay=true`로 표시한다.
- 종료 시각이 없으면 임의로 `23:59`를 넣지 않고 `endsAt=null`로 둔다.
- “재고 소진 시까지”는 종료일을 추측하지 않고 경고를 남긴다.
- 판매, 응모, 행사, 당첨 발표 등 서로 다른 기간은 별도 event로 나눈다.
- 공지에서 직접 확인 가능한 문구를 `evidence`에 보관한다.
- 근거 없는 멤버명, 장소, 판매처, 날짜를 생성하지 않는다.
- confidence가 기준보다 낮거나 날짜 충돌이 있으면 승인 화면에서 강조한다.
- LLM 모델명, 프롬프트 버전, 입력 해시, 원본 응답을 추적 가능하게 저장한다.

### 분류 초안

| 코드 | 사용자 표시명 | 예시 |
|---|---|---|
| `GOODS_SALE` | 굿즈 | 예약 판매, 상시 판매 |
| `OFFLINE_EVENT` | 오프라인 행사 | 팝업, 콜라보 카페, 전시 |
| `TICKET` | 티켓 | 예매, 선착순 판매 |
| `APPLICATION` | 응모/신청 | 추첨, 팬미팅 신청 |
| `ONLINE_EVENT` | 온라인 이벤트 | 온라인 캠페인 |
| `BROADCAST` | 방송 | 기념 방송, 특별 방송 |
| `COLLABORATION` | 콜라보 | 브랜드·게임 협업 |
| `ANNOUNCEMENT` | 일반 공지 | 기간성이 있으나 별도 분류가 어려운 공지 |
| `OTHER` | 기타 | 관리자 판단 필요 |

분류는 코드에 고정된 enum으로 시작하되, 표시명·색상·정렬 순서는 관리자가 설정할 수 있게 확장한다.

## 8. 관리자 기능

### 수집함

- 수신 시각, 기기, 알림 제목, 알림 본문 표시
- 원문 확보 여부 표시
- 중복 의심 건 묶기
- 원문 URL 입력
- 공지 전문 붙여넣기
- LLM 분석 실행/재실행
- 실패 사유와 재시도 횟수 확인

### 검수 화면

화면을 좌우 2단으로 구성한다.

- 왼쪽: 공지 원문, 원문 링크, 알림 원본
- 오른쪽: LLM이 만든 일정 초안 편집 폼

편집 필드:

- 공개 제목
- 분류
- 시작일시/종료일시
- 종일 여부
- 관련 멤버
- 장소
- 판매처
- 썸네일
- 원문 링크
- 공개 설명
- 중요도
- 공개 여부

동작:

- 승인 및 공개
- 저장 후 보류
- 반려
- 초안에서 일정 추가/삭제
- 게시된 일정 수정
- 게시 종료가 아닌 실제 일정 취소 표시
- 변경 이력 확인

### 관리자 권한

MVP는 단일 관리자 계정으로 시작한다.

- Spring Security 기반 로그인
- 비밀번호는 환경 변수에 평문 저장하지 않고 password hash 저장
- 관리자 API와 공개 API 분리
- 모든 승인·수정·반려를 audit log에 기록

향후 여러 관리자가 참여하면 `OWNER`, `EDITOR`, `REVIEWER` 역할을 추가한다.

## 9. 공개 타임라인 UI

참고 방향은 [Paimon.moe Timeline](https://paimon.moe/timeline)의 “날짜 축 위에 여러 기간을 색상 막대로 비교하는 경험”이다. 디자인과 코드를 그대로 복제하지 않고 스텔라이브 일정에 맞게 재해석한다.

### 데스크톱

- 상단에 이전 기간, 오늘, 다음 기간 이동
- 일/주 단위 날짜 헤더
- 현재 시각 또는 오늘을 나타내는 세로선
- 일정 기간을 가로 막대로 표시
- 왼쪽에 일정 제목 또는 분류 lane
- 시작 전, 진행 중, 종료 상태를 시각적으로 구분
- 마감 임박 일정에 D-day 표시
- 막대를 누르면 상세 drawer/modal 표시
- 가로 스크롤 시 일정 이름 영역은 고정

### 모바일

넓은 가로 타임라인을 그대로 축소하지 않는다.

- 기본은 “오늘 / 진행 중 / 곧 시작 / 최근 종료” 세로 agenda
- 사용자가 원할 때 가로 타임라인 보기로 전환
- 하단 sheet로 일정 상세 표시
- 필터 버튼을 상단에 고정

### 필터

- 분류
- 관련 멤버
- 진행 상태: 예정 / 진행 중 / 종료
- 기간
- 검색어

필터 상태는 URL query string에 담아 링크를 공유할 수 있게 한다.

예:

```text
/timeline?categories=GOODS_SALE,OFFLINE_EVENT&status=ACTIVE,UPCOMING
```

### 상세 정보

- 일정 제목
- 분류 badge
- 시작·종료 일시
- 남은 시간 또는 종료 여부
- 관련 멤버
- 장소/판매처
- 관리자 작성 설명
- 네이버 카페 원문 링크
- 마지막 확인/수정 시각
- 비공식 정보이며 원문 확인이 필요하다는 안내

### 접근성

- 색상만으로 분류와 상태를 구분하지 않는다.
- category label과 아이콘을 함께 사용한다.
- 키보드로 타임라인 막대에 접근 가능하게 한다.
- 충분한 명도 대비를 유지한다.
- 날짜를 screen reader가 읽을 수 있는 텍스트로 제공한다.

## 10. 프론트엔드 스택 제안

### 권장: Next.js + TypeScript

| 항목 | 선택 |
|---|---|
| 프레임워크 | Next.js |
| 언어 | TypeScript |
| 스타일 | Tailwind CSS |
| 서버 상태 | TanStack Query |
| 폼 | React Hook Form + Zod |
| 날짜 | date-fns 또는 Day.js |
| 타임라인 | 초기에는 직접 구현한 DOM/CSS grid |
| 테스트 | Vitest + React Testing Library + Playwright |

권장 이유:

- 공개 일정 페이지의 SEO와 링크 미리보기 구성이 쉽다.
- 관리자 화면과 공개 화면을 한 프로젝트에서 관리할 수 있다.
- TypeScript로 Spring API 응답 타입을 명확히 다룰 수 있다.
- 타임라인, 달력, 접근성 관련 React 생태계가 넓다.
- Java/Spring 백엔드와 역할이 분리되어 포트폴리오 구조를 설명하기 좋다.

처음부터 canvas 기반 타임라인 라이브러리를 사용하면 반응형·접근성·상세 UI 커스터마이징이 어려울 수 있다. MVP는 HTML 요소와 CSS grid로 구현하고, 데이터가 많아져 성능 문제가 확인될 때 virtual scrolling 또는 canvas를 검토한다.

대안은 Vue 경험이 더 많을 경우 `Nuxt + TypeScript`다. 단, 특별한 선호가 없다면 Next.js로 결정하는 것을 권장한다.

## 11. 백엔드 기술 스택

| 영역 | 제안 |
|---|---|
| 언어 | Java 21 |
| 프레임워크 | Spring Boot |
| API | Spring MVC + Bean Validation |
| 인증/인가 | Spring Security |
| ORM | Spring Data JPA |
| DB | PostgreSQL |
| DB migration | Flyway |
| LLM 연동 | provider adapter + structured output |
| 비동기 처리 | MVP는 DB job + scheduler, 필요 시 Redis/RabbitMQ 전환 |
| API 문서 | springdoc-openapi |
| 테스트 | JUnit 5, Mockito, Testcontainers |
| 관측성 | Actuator, Micrometer, structured log |

### 모듈 경계 예시

```text
com.stelline
├── ingestion       # Android webhook, 중복 제거
├── notice          # 공지 원문과 수집 상태
├── extraction      # LLM 요청, 결과, 프롬프트 버전
├── timeline        # 공개 일정과 조회
├── admin           # 검수·승인
├── auth            # 관리자 인증/인가
└── common          # 공통 예외, 시간, 감사 로그
```

처음부터 멀티모듈이나 마이크로서비스로 나누지 않는다. 하나의 Spring Boot 애플리케이션 안에서 패키지 경계를 지키는 모듈러 모놀리스로 시작한다.

## 12. 핵심 도메인 모델

### `notification_intake`

Android에서 받은 원본 알림 이벤트다.

- `id`
- `device_id`
- `source_package`
- `notification_key`
- `title`
- `text`
- `big_text`
- `posted_at`
- `payload_hash`
- `received_at`
- `status`

### `notice`

하나의 네이버 카페 공지를 나타낸다.

- `id`
- `source_url`
- `source_article_id`
- `source_title`
- `source_body`
- `source_completeness`
- `source_published_at`
- `author_name`
- `created_at`
- `updated_at`

여러 알림이 같은 공지를 가리킬 수 있으므로 `notification_intake`와 `notice`는 분리한다.

### `extraction_run`

- `id`
- `notice_id`
- `provider`
- `model`
- `prompt_version`
- `input_hash`
- `raw_response`
- `status`
- `error_message`
- `created_at`

### `timeline_event`

- `id`
- `notice_id`
- `display_title`
- `description`
- `category`
- `starts_at`
- `ends_at`
- `all_day`
- `location`
- `sales_channel`
- `status`
- `published_at`
- `created_at`
- `updated_at`
- `version`

### 부가 테이블

- `member`
- `timeline_event_member`
- `extraction_evidence`
- `admin_user`
- `audit_log`
- `device_credential`

### 중요한 모델링 규칙

- 공지 하나와 일정 하나를 1:1로 가정하지 않는다.
- 날짜·시간은 DB에 `timestamptz`로 저장한다.
- 하루 단위 일정은 `all_day`를 함께 저장한다.
- 게시 상태와 시간 기반 상태를 분리한다.
  - 게시 상태: `DRAFT`, `PUBLISHED`, `HIDDEN`, `CANCELLED`
  - 시간 상태: 조회 시각 기준 `UPCOMING`, `ACTIVE`, `ENDED`
- 관리자가 수정할 수 있으므로 optimistic locking용 `version`을 둔다.

## 13. API 초안

### Android 수집 API

```http
POST /api/v1/ingestions/notifications
```

- 기기 인증 필수
- `Idempotency-Key` 지원
- 같은 요청이 재전송돼도 기존 수집 ID를 반환

### 공개 API

```http
GET /api/v1/timeline-events
GET /api/v1/timeline-events/{id}
GET /api/v1/categories
GET /api/v1/members
```

조회 조건:

- `from`, `to`
- `categories`
- `members`
- `statuses`
- `keyword`

공개 API는 `PUBLISHED`인 일정만 반환한다.

### 관리자 API

```http
GET    /api/v1/admin/intakes
GET    /api/v1/admin/intakes/{id}
POST   /api/v1/admin/intakes/{id}/source
POST   /api/v1/admin/notices/{id}/extract
GET    /api/v1/admin/drafts
PATCH  /api/v1/admin/timeline-events/{id}
POST   /api/v1/admin/timeline-events/{id}/publish
POST   /api/v1/admin/timeline-events/{id}/reject
POST   /api/v1/admin/timeline-events/{id}/hide
```

## 14. 중복 처리

중복 제거는 한 가지 값에만 의존하지 않는다.

1. 원문 article ID가 있으면 가장 강한 식별자로 사용한다.
2. 없으면 `sourcePackage + notificationKey + postedAt`을 사용한다.
3. 알림 key가 바뀌는 경우를 위해 정규화한 제목·본문·시간의 hash를 비교한다.
4. 유사 공지를 자동 삭제하지 않고 관리자에게 “중복 의심”으로 표시한다.

HTTP 재시도에 따른 기술적 중복과, 같은 공지의 서로 다른 알림이라는 업무상 중복을 구분한다.

## 15. 배포 구성

개인 Ubuntu 서버에서 Docker Compose로 운영한다.

```text
Internet
   │
Cloudflare or Nginx
   │
   ├── Frontend (Next.js)
   └── Spring Boot API
          ├── PostgreSQL
          └── LLM Provider API

Android Collector ──HTTPS──> Spring Boot API
```

MVP 컨테이너:

- `frontend`
- `backend`
- `postgres`
- `reverse-proxy`

Redis와 메시지 브로커는 실제 필요가 생기기 전까지 추가하지 않는다.

### 운영 필수 항목

- TLS 인증서
- DB 자동 백업 및 복구 테스트
- secrets를 Git에 커밋하지 않기
- Android 기기 마지막 수신 시각 모니터링
- LLM 실패율과 비용 기록
- 관리자 승인 대기 건수 표시
- `/actuator/health` 기반 상태 확인
- 로그에 알림 전문, 쿠키, API key를 그대로 남기지 않기

## 16. MVP 범위

### 포함

- Android에서 네이버 카페 알림 감지
- 특정 package/문구 기반 필터
- 서버로 알림 전송 및 재시도
- 수집함 및 중복 처리
- 관리자의 URL/원문 보완
- LLM JSON 구조화 추출
- 관리자 수정·승인·반려
- 굿즈/오프라인 행사 중심 공개 타임라인
- 분류·멤버·진행 상태 필터
- 모바일 agenda 화면
- 원문 링크 및 비공식 안내

### 제외

- 네이버 카페 주기적 크롤링
- 네이버 계정 쿠키의 서버 보관
- 접근성 서비스를 이용한 네이버 앱 자동 조작
- LLM 결과 자동 게시
- 사용자 회원가입
- 사용자 개인 알림
- 여러 카페 동시 지원
- 자체 모바일 앱의 스토어 배포
- 마이크로서비스

## 17. 개발 단계

### 0단계: 기술 검증 Spike

가장 먼저 Android 앱 하나를 만들어 실제 네이버 카페 알림을 JSON으로 로컬 저장한다.

완료 조건:

- 실제 공지 알림 10건 이상 샘플 확보
- 특정 카페·작성자 식별 가능 여부 확인
- 제목·본문·URL·게시글 ID 포함 여부 확인
- 묶음 알림/중복 알림 확인
- 화면이 꺼진 상태에서 수신 확인
- 기기 재부팅 후 리스너 재연결 확인

이 단계 결과에 따라 원문 자동 수집률 목표를 확정한다.

### 1단계: 수동 운영 가능한 MVP

- Spring Boot 프로젝트 생성
- PostgreSQL/Flyway 구성
- Android webhook과 멱등 처리
- 관리자 수집함
- 원문 붙여넣기
- 일정 수동 생성·승인
- 공개 타임라인

이 단계에서는 LLM 없이도 서비스 전체 흐름이 동작해야 한다.

### 2단계: LLM 초안

- JSON schema와 prompt versioning
- 공지 하나에서 여러 일정 추출
- evidence/confidence/warning 표시
- 실패 재시도와 비용 기록
- 관리자 수정 전후 비교

### 3단계: 자동화와 운영 안정화

- 알림에 URL이 있는 경우 원문 확보 실험
- Android Room/WorkManager 재전송
- 기기 heartbeat
- 백업/복구
- 관리자 audit log
- 모니터링과 오류 알림

### 4단계: 사용자 경험 확장

- D-day
- 일정 공유 이미지/Open Graph
- 캘린더 구독(iCalendar)
- 관심 멤버/분류 개인 설정
- 마감 임박 알림

## 18. 테스트 전략

### 백엔드 단위 테스트

- 날짜 정규화
- 시간 상태 계산
- 중복 hash
- 승인 상태 전이
- 공개 API가 초안을 노출하지 않는지

### 통합 테스트

Testcontainers로 PostgreSQL을 사용한다.

- webhook 멱등성
- Flyway migration
- JPA query와 기간 겹침 조건
- 동시 승인 시 optimistic locking
- 인증되지 않은 관리자 API 차단

기간 겹침 조회의 기본 조건:

```text
event.startsAt <= query.to
AND (event.endsAt IS NULL OR event.endsAt >= query.from)
```

### LLM 평가

실제 공지를 개인정보와 불필요한 내용을 제거한 fixture로 만든다.

- 정확한 시작일/종료일
- 한 공지의 여러 기간 분리
- 연도 생략
- 종료일 없음
- 재고 소진 시까지
- 날짜 변경 공지
- 취소 공지

LLM 결과 문자열 전체를 snapshot으로 비교하기보다 구조화 필드와 필수 경고를 검증한다.

### Android 테스트

- 네이버 카페 외 앱 알림 차단
- 동일 알림 재수신
- 네트워크 단절 후 복구
- 서버 5xx 재시도
- 잘못된 인증서/서명 거절
- 기기 재부팅
- 절전 모드

## 19. 위험 요소와 대응

| 위험 | 영향 | 대응 |
|---|---|---|
| 알림에 원문 URL이 없음 | 완전 자동화 불가 | 공유 기능/붙여넣기 보완 경로를 MVP에 포함 |
| 네이버 앱 알림 형식 변경 | 필터·파싱 실패 | 원본 샘플 저장, parser version, 관리자 경고 |
| Android 제조사 절전 정책 | 알림 누락 | 전용 기기, 배터리 최적화 안내, heartbeat |
| LLM 날짜 환각 | 잘못된 일정 공개 | evidence/confidence + 관리자 승인 필수 |
| 같은 공지의 중복 알림 | 중복 타임라인 | 멱등키, article ID, hash, 중복 의심 UI |
| 공지 수정/취소 감지 어려움 | 오래된 정보 노출 | 수정 공지 처리, 마지막 확인 시각, 관리자 수정 |
| 회원 전용 콘텐츠 | 서버 원문 접근 불가 | 계정 쿠키 저장 제외, 관리자 보완 |
| 팬덤 IP/상표 사용 | 서비스 오인·분쟁 | 비공식 표기, 출처 링크, 최소한의 이미지 사용 |
| LLM 비용 증가 | 운영비 증가 | 승인 대상만 분석, input hash 캐시, 재실행 제한 |

## 20. 성공 지표

MVP에서는 사용자 수보다 운영 품질을 먼저 본다.

- 알림 수신 성공률
- 중복을 제외한 공지 감지율
- 알림 수신부터 수집함 생성까지 걸린 시간
- 원문 자동 확보율
- LLM 초안에서 날짜 수정이 필요했던 비율
- 초안 생성부터 관리자 승인까지 걸린 시간
- 잘못 공개된 일정 건수
- Android 기기 마지막 정상 수신 시각

초기 목표 예시:

- 알림 수신 후 1분 이내 수집함 생성
- LLM 결과의 자동 공개 0건
- 출처 링크가 없는 공개 일정 0건
- 잘못된 날짜가 공개된 일정 0건

## 21. 먼저 결정하거나 검증할 항목

1. 대상 네이버 카페와 알림을 보낼 작성자 목록
2. 실제 Android 알림 payload에 들어오는 필드
3. 회원 전용 공지 비율
4. 관리자가 하루에 처리할 것으로 예상되는 공지 수
5. 공개 타임라인에 포함할 1차 분류
6. 멤버별 필터가 필요한지
7. 공식 이미지/멤버 이미지를 사용할지, 텍스트 중심으로 시작할지
8. LLM 공급자와 월 운영비 한도
9. 관리자 로그인 방식
10. 서비스 도메인과 비공식 서비스 고지 문구

## 22. 바로 다음 작업

전체 웹 개발보다 **Android 알림 payload 검증**을 먼저 한다. 이 결과가 자동화 범위와 관리자 작업량을 결정하기 때문이다.

첫 구현 단위:

1. 빈 Android 앱 생성
2. `NotificationListenerService` 등록
3. 알림 접근 권한 설정 화면 연결
4. 네이버 카페 앱 알림만 필터
5. 허용된 extras를 앱 내부 JSON 로그로 표시
6. 실제 공지 알림 10건 수집
7. 샘플을 기준으로 서버 webhook DTO 확정

그다음 Spring Boot 수집 API와 수동 관리자 흐름을 구현한다.

## 23. 참고 자료

- [Paimon.moe Timeline](https://paimon.moe/timeline)
- [Android NotificationListenerService 공식 문서](https://developer.android.com/reference/android/service/notification/NotificationListenerService.html)
- [Android Notification extras 공식 문서](https://developer.android.com/reference/android/app/Notification.html#extras)
- [네이버 카페 고객센터 - 게시글 알림은 모바일 카페 앱으로 제공](https://help.naver.com/service/5622/contents/15212?lang=ko&osType=PC)
- [NAVER Developers API 서비스 이용약관](https://developers.naver.com/products/terms/)

