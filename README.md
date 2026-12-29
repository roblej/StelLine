# StelLine

[![Live Demo](https://img.shields.io/badge/Live%20Demo-stelline.date-6366f1?style=flat-square)](https://stelline.date/)
[![Backend CI](https://github.com/roblej/StelLine/actions/workflows/backend.yml/badge.svg)](https://github.com/roblej/StelLine/actions/workflows/backend.yml)
[![Web CI](https://github.com/roblej/StelLine/actions/workflows/web.yml/badge.svg)](https://github.com/roblej/StelLine/actions/workflows/web.yml)
[![License: MIT](https://img.shields.io/badge/License-MIT-blue.svg?style=flat-square)](./LICENSE)

스텔라이브의 굿즈 판매·오프라인 행사·음원 발매 등 공식 공지 기반의 기간성 일정을 한눈에 확인할 수 있는 비공식 타임라인 서비스입니다.  
네이버 카페 공지를 자동으로 수집하고 LLM으로 일정을 구조화한 뒤, 관리자 검수를 거친 일정만 공개 타임라인에 노출합니다.

> **배포 서비스**: [https://stelline.date](https://stelline.date/)

## 화면 미리보기

### 공개 타임라인 (Desktop)
![StelLine 공개 타임라인 데스크톱 화면](./docs/images/timeline-desktop.png)

### 관리자 검수 대시보드 & 모바일 타임라인
<table>
  <tr>
    <td width="68%" align="center" valign="top">
      <img src="./docs/images/admin-dashboard.png" alt="관리자 타임라인 검수 대시보드" />
      <br /><sub>관리자 대시보드 (초안·게시됨·반려 검수 및 원문 대조)</sub>
    </td>
    <td width="32%" align="center" valign="top">
      <img src="./docs/images/timeline-mobile.png" alt="모바일 공개 타임라인 화면" width="240" />
      <br /><sub>모바일 타임라인 (진행 중·마감 임박순 뷰)</sub>
    </td>
  </tr>
</table>

## 주요 기능

- **기간성 공지·이벤트 타임라인**: 공개 타임라인에서 게시된 일정을 카테고리별 색상과 기간으로 확인하고, 원문 네이버 카페 게시글로 이동할 수 있습니다.
- **네이버 카페 공지 수집 및 LLM 일정 추출**: Android 앱이 네이버 카페 새 공지 알림을 수집해 서버로 전달하고, 분석 워커가 게시글 본문을 읽어 Ollama 기반 LLM으로 일정 제목·기간·분류 초안을 생성합니다.
- **관리자 대시보드**: 초안 검수·승인·반려, 게시 중인 일정 수정 및 게시 내리기, 원문 대조와 낙관적 잠금(`version`) 기반 동시 수정 보호를 지원합니다.
- **방문자 분석**: 공개 타임라인 방문을 IP 해시 기반으로 집계하고 일별 요약과 Prometheus/Grafana 지표로 시각화합니다.

## 일정 처리 파이프라인

```mermaid
flowchart LR
    A["네이버 카페 새 공지 알림<br/>(Android AlertApp)"] --> B["게시글 식별·본문 수집<br/>(Spring Boot)"]
    B --> C["LLM 일정 구조화<br/>(Ollama Worker)"]
    C --> D["초안 저장<br/>(DRAFT)"]
    D --> E["관리자 원문 대조·검수<br/>(/admin)"]
    E -->|승인| F["공개 타임라인 게시<br/>(PUBLISHED)"]
    E -->|반려·철회| G["비공개 처리<br/>(REJECTED)"]
```

## 핵심 설계 결정

| 과제 | 선택한 설계 | 기대 효과 및 결과 |
| --- | --- | --- |
| **네이버 카페 공지 수집 제약** | 주기적 크롤링 대신 Android 알림 리스너로 새 공지 이벤트를 수집하고, 기존 공지 백필은 일회성 작업으로 분리 | 불필요한 폴링 부하와 차단 리스크를 줄이면서 새 공지를 실시간으로 수집 |
| **LLM 출력의 환각·날짜 오인식 리스크** | 추출 결과를 바로 공개하지 않고 `DRAFT → 관리자 검수 → PUBLISHED` 2단계 파이프라인과 낙관적 잠금(`version`) 적용 | 잘못된 일정 노출을 원천 차단하고, 관리자 동시 편집 시 데이터 덮어쓰기 방지 |
| **사설 서버 환경의 공개·관리자 망 분리** | Cloudflare Tunnel + Nginx 경로 allowlist·rate limit으로 공개 경로만 허용하고, 관리자·수집기·모니터링은 Tailscale 내부망으로 격리 | 공인 포트 개방 없이 외부 공격 표면을 최소화하고 운영 도구 접근 통제 |
| **방문자 지표와 개인정보 보호 균형** | 원문 IP 대신 해시 기반으로 일별 방문자를 집계하고 보존 기간 정책과 Flyway 스키마 마이그레이션 적용 | 개인정보 저장 없이 트래픽 추이를 모니터링하고 DB 스키마 변경을 안전하게 관리 |

## 아키텍처

```mermaid
flowchart TB
    subgraph Public["공개 인터넷"]
        User["사용자 브라우저"]
        CF["Cloudflare Tunnel"]
    end

    subgraph Tailscale["Tailscale 내부 네트워크"]
        Admin["관리자 브라우저"]
        Prom["Prometheus / Grafana<br/>Discord Alerting"]
        AlertApp["Android AlertApp<br/>네이버 카페 알림 수집"]
        Nginx["Public Nginx Proxy<br/>allowlist · rate limit<br/>HSTS · CSP"]
        Web["Next.js Web<br/>공개 타임라인 · /admin"]
        Backend["Spring Boot Backend<br/>인증 · 공지 수집 · LLM 분석 · 방문자 집계"]
        DB[("PostgreSQL")]
        Ollama["Ollama<br/>(선택적 로컬 LLM)"]
    end

    User --> CF --> Nginx --> Web --> Backend --> DB
    Admin --> Web
    AlertApp -->|Bearer token| Backend
    Backend --> Ollama
    Prom -->|/actuator/prometheus| Backend
```

- 공개 트래픽은 Cloudflare Tunnel을 통해 `public-proxy`(Nginx)로만 유입되며, 허용된 공개 경로 외에는 404로 차단합니다.
- 관리자·수집기·모니터링 엔드포인트는 Tailscale 내부 네트워크에서만 접근할 수 있습니다.

## 기술 스택

| 영역 | 기술 |
| --- | --- |
| Frontend | Next.js 15, React 19, TypeScript |
| Backend | Java 21, Spring Boot 4, Spring Security, Spring Data JPA, Flyway |
| Database | PostgreSQL 17 (테스트용 H2) |
| LLM | Ollama 기반 로컬 일정 추출 워커 |
| Android | Android SDK (Java 17), 네이버 카페 알림 리스너 |
| Infra / Ops | Docker Compose, Nginx, Cloudflare Tunnel, Tailscale, GitHub Actions, GHCR |
| Monitoring | Prometheus, Grafana, Discord Webhook Alerting |

## 보안 및 운영

- **관리자 인증**: Spring Security 세션 기반 로그인과 BCrypt 비밀번호 해시를 사용하며, 세션 쿠키는 `HttpOnly`, `SameSite=Lax`, `SESSION_COOKIE_SECURE` 환경 변수로 `Secure` 속성을 제어합니다.
- **수집기 인증**: 컬렉터·하트비트 엔드포인트는 `COLLECTOR_API_TOKEN` Bearer 토큰으로 보호하며, 운영 Compose에서는 토큰 미설정 시 기동을 즉시 실패하도록 검증합니다.
- **엣지 보호**: 공개 Nginx 프록시에서 경로 allowlist, 요청 속도 제한(rate limit), HSTS, CSP, `X-Frame-Options` 등 보안 헤더를 적용합니다.
- **네트워크 격리**: 관리자 화면, DB, Prometheus/Grafana, 수집기 API는 Tailscale 내부 네트워크로 격리하고 공개 포트를 최소화합니다.
- **데이터 관리**: Flyway 버전별 마이그레이션으로 스키마를 관리하고, 방문자 로그는 해시된 IP와 보존 기간 정책으로 운영합니다.
- **테스트**: 외부 Naver 인증 없이 모의 응답과 H2 기반 통합 테스트로 수집·분석·인증·타임라인 흐름을 검증합니다.
- **모니터링**: `/actuator/prometheus` 지표를 Prometheus로 수집하고 Grafana 대시보드와 Discord 경보로 세션 만료·수집기 침묵 등을 감지합니다.

## 빠른 검증 (테스트 · 빌드)

아래 명령은 **저장소 루트**에서 실행하며, 외부 네이버 인증이나 PostgreSQL 없이 바로 검증할 수 있습니다.

### 백엔드 통합 테스트 (Java 21 · H2)

```bash
(cd apps/backend && ./gradlew test)
```

### 프론트엔드 빌드 확인 (Node.js 22)

```bash
(cd apps/web && npm ci && npm run build)
```

> 프론트엔드 개발 서버(`npm run dev`)를 로컬에서 실행하려면 백엔드(`http://localhost:8080`)가 함께 실행 중이어야 합니다.  
> PostgreSQL 실행, 환경 변수(`.env`), Ollama 연동 및 운영 배포 방법은 아래 모듈별 문서를 참고하세요.

## 저장소 구조

```text
StelLine/
├── apps/
│   ├── web/        # Next.js 공개 타임라인 및 관리자 화면
│   ├── backend/    # Spring Boot API·공지 수집·LLM 분석·방문자 집계
│   └── alert-app/  # 네이버 카페 알림 수집 Android 앱
├── infra/          # Docker Compose, Nginx, 모니터링, Tailscale/GHCR 배포
├── docs/           # 기획 문서 및 README 스크린샷
└── .github/        # CI/CD 워크플로
```

## 문서

- [프론트엔드 (`apps/web`)](./apps/web/README.md)
- [백엔드 (`apps/backend`)](./apps/backend/README.md)
- [Android 알림 수집기 (`apps/alert-app`)](./apps/alert-app/README.md)
- [운영 인프라 (`infra`)](./infra/README.md)
- [초기 기획 문서 (`docs/PROJECT_PLAN.md`)](./docs/PROJECT_PLAN.md)

## 면책 조항 및 라이선스

본 프로젝트는 스텔라이브 및 네이버와 공식적으로 관련이 없는 비공식 팬 프로젝트이며, 모든 상표와 콘텐츠의 권리는 각 권리자에게 있습니다.

이 프로젝트는 [MIT License](./LICENSE)로 배포됩니다.
