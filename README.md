# StelLine

[![Live Demo](https://img.shields.io/badge/Live%20Demo-stelline.date-6366f1?style=flat-square)](https://stelline.date/)
[![Backend CI](https://github.com/roblej/StelLine/actions/workflows/backend.yml/badge.svg)](https://github.com/roblej/StelLine/actions/workflows/backend.yml)
[![Web CI](https://github.com/roblej/StelLine/actions/workflows/web.yml/badge.svg)](https://github.com/roblej/StelLine/actions/workflows/web.yml)
[![License: MIT](https://img.shields.io/badge/License-MIT-blue.svg?style=flat-square)](./LICENSE)

공식 네이버 카페 공지에는 굿즈 판매·오프라인 행사·음원 발매 같은 기간성 일정이 흩어져 있어 마감 기한을 놓치기 쉽습니다.<br />
StelLine은 네이버 카페 새 공지 알림을 수집해 로컬 LLM으로 일정을 구조화하고, 관리자 검수를 거친 일정만 공개 타임라인에 노출하는 비공식 일정 서비스입니다.

> **배포 서비스**: [https://stelline.date](https://stelline.date/)
> **기여 범위**: 개인 프로젝트 · 백엔드, 웹, Android 수집기, 배포·모니터링 전 과정 설계 및 구현

## 화면 미리보기

### 공개 타임라인 (Desktop)
![StelLine 공개 타임라인 데스크톱 화면](./docs/images/timeline-desktop.png)

### 관리자 검수 대시보드 & 모바일 타임라인
<table>
  <tr>
    <td width="68%" align="center" valign="top">
      <img src="./docs/images/admin-dashboard.png" alt="관리자 타임라인 검수 대시보드" />
      <br /><sub>관리자 대시보드 (초안·게시됨·반려 검수 및 원문 링크 대조)</sub>
    </td>
    <td width="32%" align="center" valign="top">
      <img src="./docs/images/timeline-mobile.png" alt="모바일 공개 타임라인 화면" width="240" />
      <br /><sub>모바일 타임라인 (진행 중·마감 임박순 뷰)</sub>
    </td>
  </tr>
</table>

## 아키텍처

```mermaid
flowchart TB
    subgraph Public["공개 인터넷"]
        User["사용자 브라우저"]
        CF["Cloudflare"]
    end

    subgraph TailscaleNet["Tailscale 내부망 (VPN)"]
        Admin["관리자 브라우저"]
    end

    subgraph Server["운영 서버 호스트 (Tailscale 내부 서버 · 공인 포트 미개방)"]
        subgraph HostProc["호스트 프로세스"]
            AlertApp["Waydroid · Android AlertApp<br/>네이버 카페 알림 수집"]
            BrowserReader["Browser Reader + Chromium<br/>naver_browser_reader.py<br/>(회원 전용 공지 fallback)"]
        end

        subgraph Compose["Docker Compose 내부 네트워크"]
            Cloudflared["cloudflared<br/>(public 프로필)"]
            Nginx["Nginx<br/>public-proxy · allowlist · rate limit<br/>HSTS · CSP"]
            Web["Next.js Web<br/>공개 타임라인 · /admin<br/>(TAILSCALE_IP:3100)"]
            Backend["Spring Boot Backend<br/>인증 · 공지 수집 · LLM 분석 · 방문자 집계<br/>(TAILSCALE_IP:8080)"]
            DB[("PostgreSQL<br/>(TAILSCALE_IP:5432)")]
            Ollama["Ollama<br/>(로컬 LLM)"]
            Prom["Prometheus<br/>(monitoring 프로필 · :9090)"]
            Grafana["Grafana<br/>(monitoring 프로필 · :3200)"]
        end
    end

    subgraph External["외부 서비스"]
        Naver["네이버 검색 API /<br/>공개 게시글 API · 카페"]
        Discord["Discord"]
    end

    User --> CF
    CF -->|"Cloudflare Tunnel (아웃바운드 연결)"| Cloudflared
    Cloudflared --> Nginx --> Web --> Backend --> DB

    Admin -->|"Tailscale (:3100 /admin)"| Web
    Admin -->|"Tailscale (:3200)"| Grafana

    AlertApp -->|"내부망 · Bearer (:8080)"| Backend
    Backend -->|"회원 전용 공지 fallback"| BrowserReader
    BrowserReader -->|"로그인된 Chromium"| Naver
    Backend -->|"검색 · 공개 게시글 조회"| Naver
    Backend --> Ollama

    Prom -->|scrape| Backend
    Grafana -->|query| Prom
    Grafana -->|Webhook| Discord
```

- 운영 서버는 공인 포트를 열지 않은 Tailscale 내부 서버입니다. `Cloudflare`는 외부 서비스이며, 서버 내부의 `cloudflared` 컨테이너가 아웃바운드 터널을 유지하면서 Docker Compose 네트워크의 `public-proxy`(Nginx)로 공개 트래픽을 전달합니다.
- 알림 수집 → LLM 초안(`DRAFT`) 또는 검색 기반 fallback 초안 → 관리자 검수(`/admin`) → 공개(`PUBLISHED`) 순서로 일정이 처리됩니다.
- 공개 트래픽은 Cloudflare Tunnel과 Nginx(`public-proxy`)의 경로 allowlist를 통과한 요청만 허용하며, 공개 메인 페이지와 API에 rate limit을 적용합니다(모든 정적 자산에 적용되지는 않습니다). `public`과 `monitoring`은 모두 선택적 Docker Compose 프로필입니다.
- `infra/compose.prod.yml`에는 Ollama 서비스가 정의되어 있고, LLM 분석 워커는 `CAFE_ANALYSIS_WORKER_ENABLED` 설정으로 켭니다.
- 관리자(`/admin`), 모니터링(`Prometheus`/`Grafana`), DB는 Tailscale IP에만 바인딩하여 내부망으로 격리하고, 알림 수집기(`AlertApp`)는 운영 서버 호스트의 Waydroid에서 동작합니다. 상세한 파이프라인·보안·운영 내용은 [백엔드 문서](./apps/backend/README.md)와 [인프라 문서](./infra/README.md)를 참고하세요.

## 핵심 설계 결정

| 과제 | 선택한 설계 | 판단 근거 및 트레이드오프 |
| --- | --- | --- |
| **네이버 카페 공지 수집 제약** | 주기적 크롤링 대신 Android 알림 리스너로 새 공지 이벤트를 수집하고, 기존 공지 백필은 일회성 작업으로 분리 | 폴링 부하와 차단 리스크를 줄이지만, 호스트의 상시 Waydroid·로그인/알림 세션 유지가 필요하고 누락 공지는 일회성 백필에 의존 |
| **LLM 출력의 환각·날짜 오인식 리스크** | `DRAFT → 관리자 검수 → PUBLISHED` 2단계 파이프라인과 원문 링크 대조, 낙관적 잠금(`version`) 적용 | 자동 노출과 동시 편집 덮어쓰기를 막고, LLM 비활성화·카페명 불일치 시 공개 검색에서 일치하는 게시글에 한해 검색 기반 초안을 생성하지만, 완전 자동화 대비 관리자 검수 지연이 발생 |
| **사설 서버 환경의 공개·관리자 망 분리** | Cloudflare Tunnel + Nginx allowlist로 공개 경로만 허용하고 공개 페이지·API에 rate limit을 적용하며, 관리자·수집기·모니터링은 Tailscale과 BCrypt 세션/Bearer 토큰으로 보호 | 공인 포트 개방 없이 공격 표면을 최소화하지만, 단일 호스트 SPOF와 Cloudflare Tunnel/Tailscale 연결 의존성이 생김 |
| **방문자 지표와 개인정보 보호 균형** | 원문 IP 대신 해시 기반 일별 방문자를 집계하고 보존 기간 정책과 Flyway 마이그레이션을 적용, Prometheus/Grafana/Discord로 지표·경보 제공 | 원문 IP를 저장하지 않고 트래픽 추이를 파악하며 스키마를 안전하게 관리하지만, 공유 NAT/IP 뒤 사용자를 구분하지 못하고 장기적인 사용자 단위 추적에 한계 |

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

## 빠른 검증 (테스트 · 빌드)

아래 명령은 **저장소 루트**에서 실행하며, 외부 네이버 인증이나 PostgreSQL 없이 바로 검증할 수 있습니다.

```bash
# 백엔드 통합 테스트 (Java 21 · H2)
(cd apps/backend && ./gradlew test)

# 프론트엔드 빌드 확인 (Node.js 22)
(cd apps/web && npm ci && npm run build)
```

> 로컬 개발 서버(`npm run dev`)는 백엔드(`http://localhost:8080`)가 함께 실행 중이어야 하며, PostgreSQL·환경 변수·Ollama·배포 설정은 모듈별 문서를 참고하세요.

## 저장소 구조 및 문서

| 경로 | 설명 |
| --- | --- |
| [`apps/web`](./apps/web/README.md) | Next.js 공개 타임라인 및 관리자 화면 |
| [`apps/backend`](./apps/backend/README.md) | Spring Boot API·공지 수집·LLM 분석·방문자 집계 |
| [`apps/alert-app`](./apps/alert-app/README.md) | 네이버 카페 알림 수집 Android 앱 |
| [`infra`](./infra/README.md) | Docker Compose, Nginx, 모니터링, Tailscale/GHCR 배포 |
| [`docs/PROJECT_PLAN.md`](./docs/PROJECT_PLAN.md) | 초기 기획 문서 (아카이브 · 초기 설계 기록) |

## 면책 조항 및 라이선스

본 프로젝트는 스텔라이브 및 네이버와 공식적으로 관련이 없는 비공식 팬 프로젝트이며, 모든 상표와 콘텐츠의 권리는 각 권리자에게 있습니다.

이 프로젝트는 [MIT License](./LICENSE)로 배포됩니다.
