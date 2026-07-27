# StelLine-BE

StelLine의 백엔드 및 알림 수집 도구를 관리하는 저장소다.

현재 구현:

- [`AlertApp`](./AlertApp): Android 네이버 카페 알림을 수집하고 Spring 서버로
  전달하는 기술 검증 앱
- [`Server`](./Server): Android 알림을 수신하면 네이버 카페 공개 검색 API의
  게시글 제목 일치 검색을 실행하고 PostgreSQL에 검수 초안을 저장하는 서버

현재 연결 흐름:

```text
네이버 카페 알림
  → Android NotificationListenerService
  → POST /api/v1/notifications/naver-cafe
  → CafeArticleTitleSearchService
  → NAVER 카페글 검색 API
  → 공지사항 메뉴에서 작성자·게시 시각 보강
  → PostgreSQL notice / timeline_event DRAFT
  → 관리자 승인
  → timeline_event PUBLISHED
```
