# StelLine BE

이 문서는 [운영 브랜치 `production`](https://github.com/roblej/StelLine-BE/tree/production)을 기준으로 합니다. 로컬에서 운영과 같은 코드로 실행하려면 해당 브랜치를 사용합니다.

스텔라이브 네이버 카페 공지를 수집해 관리자 검수용 타임라인 초안으로 만드는 백엔드입니다.

- [AlertApp](./AlertApp/README.md)은 Ubuntu Server의 Waydroid에서 네이버 카페 앱 알림을 받아 Spring 서버에 전달합니다.
- [Server](./Server/README.md)는 알림 수신, 게시글 조회, Ollama 분석, PostgreSQL 저장과 공개·관리자 API를 담당합니다.

## 수집과 검수

1. AlertApp이 네이버 카페 알림을 `POST /api/v1/notifications/naver-cafe`로 전달합니다.
2. 분석이 설정된 카페의 알림은 분석 큐에 들어갑니다. 워커는 알림에 해당하는 글을 식별하고 제목과 본문으로 일정 제목, 기간, 분류를 추출합니다.
3. 분석 결과는 PostgreSQL에 검수용 초안으로 저장됩니다. 관리자가 승인하면 공개 타임라인에 표시되며, 이미 게시된 일정도 반려해 공개 목록에서 내릴 수 있습니다.
4. 분석 큐 대상 외의 알림은 설정된 대상 카페에 대해 공개 검색으로 제목이 정확히 일치하는 게시글을 찾고 초안을 저장합니다.

## 실행과 배포

- 로컬 실행에는 Java 21과 PostgreSQL이 필요합니다. 실행 명령, 환경 변수, API 예시는 [서버 README](./Server/README.md)에 있습니다.
- GitHub Actions가 서버 테스트를 실행합니다. `production` 브랜치에 푸시하면 테스트 통과 후 `ghcr.io/roblej/stelline-be:production` 이미지를 발행합니다. 워크플로 정의는 [backend.yml](https://github.com/roblej/StelLine-BE/blob/production/.github/workflows/backend.yml)에서 확인할 수 있습니다.
