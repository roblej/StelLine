# StelLine 운영 인프라 (GitHub Actions + Tailscale + GHCR)

이 문서는 `main` 브랜치 푸시 시 백엔드/프론트엔드 이미지를 GHCR에 발행하고, Tailscale SSH로 운영 서버에 자동 배포하며, 새 서버는 `bootstrap.sh`로 한 번에 준비하는 방법을 설명합니다.

## 전체 흐름

1. `apps/backend/**` 변경 → `Backend CI/CD` 테스트 → `ghcr.io/roblej/stelline/backend` 발행 → 운영 서버 `backend` 재기동
2. `apps/web/**` 변경 → `Frontend CI/CD` 빌드 → `ghcr.io/roblej/stelline/web` 발행 → 운영 서버 `frontend` 재기동
3. `apps/alert-app/**` 변경 → `AlertApp CI/CD` 디버그 APK 빌드 → 실행 중인 Waydroid에 APK 자동 설치·업데이트 (`.github/workflows/alert-app.yml`)
4. 운영 서버 최초 구성 또는 Waydroid/APK 설치 → `Bootstrap Server` 수동 실행 (`workflow_dispatch`)

배포는 `SERVER_USER@SERVER_TAILSCALE_IP`로 Tailscale SSH 접속 후 진행되며, 서버에는 SSH 개인키를 저장하지 않습니다. `docker login ghcr.io`는 GitHub Actions의 `GITHUB_TOKEN`을 표준입력으로만 전달하고 작업 종료 시 항상 `docker logout ghcr.io`를 실행합니다.

## 1. Tailscale Admin Console 설정

### ACL (`Access Controls`)

GitHub Actions가 발급받는 노드에 `tag:ci`를 붙이고, `tag:ci`에서 운영 서버로 Tailscale SSH가 가능하도록 허용합니다. 서버 노드에는 별도 태그(예: `tag:server`)를 붙이거나, 아래 `dst`를 실제 서버 호스트명/태그로 맞춥니다.

```json
{
  "tagOwners": {
    "tag:ci": ["autogroup:admin"],
    "tag:server": ["autogroup:admin"]
  },
  "ssh": [
    {
      "action": "accept",
      "src": ["tag:ci"],
      "dst": ["tag:server"],
      "users": ["autogroup:nonroot"]
    }
  ]
}
```

- `users`는 서버 계정에 맞게 조정합니다(예: `SERVER_USER`와 동일한 계정).
- 운영 서버 방화벽/보안그룹은 Tailscale 인터페이스에서의 SSH(22)와 서비스 포트 접근을 허용해야 합니다.

### OAuth Client 생성

1. Tailscale Admin Console → **Settings → OAuth clients → Generate OAuth client**
2. Scopes: **Auth Keys → Write** (tag이 붙은 노드 등록용, `tailscale/github-action@v3` 필수)
3. Tags: `tag:ci`
4. 생성된 Client ID / Secret을 GitHub Secrets에 등록합니다.

### 서버 최초 1회 설정

운영 서버에 Tailscale이 로그인된 상태에서 Tailscale SSH를 활성화합니다.

```bash
sudo tailscale set --ssh
tailscale ip -4
```

출력된 Tailscale IP를 GitHub Secret `SERVER_TAILSCALE_IP`에 넣습니다. 서버에 별도 SSH 공개키/개인키를 배포할 필요는 없습니다.

## 2. GitHub Secrets

Repository → **Settings → Secrets and variables → Actions**에 아래 5개를 등록합니다.

| Secret | 설명 |
| --- | --- |
| `TS_OAUTH_CLIENT_ID` | Tailscale OAuth Client ID |
| `TS_OAUTH_SECRET` | Tailscale OAuth Client Secret |
| `SERVER_TAILSCALE_IP` | 운영 서버의 Tailscale IPv4 주소 |
| `SERVER_USER` | 운영 서버 리눅스 계정명 (`sudo` 사용 가능해야 함) |
| `ALERT_APP_DEBUG_KEYSTORE_B64` | 고정 디버그 서명 키(base64). `AlertApp CI/CD` 배포와 `install_waydroid=true` 부트스트랩에 필요 |

`GITHUB_TOKEN`은 워크플로 권한(`packages: write/read`)으로 자동 제공되므로 별도 Secret이 필요 없습니다.

> **`SERVER_USER` 사전 조건 (`Bootstrap Server` 실행 시)**: 부트스트랩은 SSH 비대화형 세션에서 Docker/systemd/Waydroid를 설치하므로 `SERVER_USER`에게 **비밀번호 없이 실행 가능한 sudo(`NOPASSWD`)** 가 설정되어 있어야 합니다. 예: `/etc/sudoers.d/stelline-bootstrap`에 `<SERVER_USER> ALL=(ALL) NOPASSWD:ALL`을 추가하고 `visudo -cf`로 검증합니다. `NOPASSWD`가 없으면 `bootstrap.sh`가 `Non-interactive sudo (NOPASSWD) is required for bootstrap...` 오류로 즉시 중단합니다. `NOPASSWD:ALL`은 부트스트랩 편의를 위한 선택이며, 더 엄격한 환경에서는 필요한 명령만 허용하도록 범위를 좁힐 수 있습니다.

## 3. 최초 부트스트랩 (`Bootstrap Server`)

GitHub Actions → **Bootstrap Server** → **Run workflow**에서 아래 입력을 선택합니다.

- `install_waydroid`: Waydroid + AlertApp APK 자동 설치 여부 (기본 `false`)
- `ollama_model`: 스택 기동 후 `ollama pull` 할 모델명 (선택, 비우면 `.env`의 `CAFE_ANALYSIS_MODEL` 사용)

워크플로는 다음을 수행합니다.

1. (Waydroid 선택 시) `apps/alert-app` 디버그 APK 빌드
2. `infra/`, `apps/backend/ops/naver_browser_reader.py`, (선택 시) APK를 `~/StelLine`에 tar 업로드
3. **System phase**: `~/StelLine/infra/scripts/bootstrap.sh --phase=system` 실행 (Docker 설치가 선행되므로 GHCR 로그인 전에 완료)
4. `.env`에 `DB_PASSWORD`와 `TAILSCALE_IP`가 채워져 있으면 **Stack phase**: 서버 잠금(`flock -w 300 /tmp/stelline-deploy.lock`) 안에서 GHCR 로그인 → `bootstrap.sh --phase=stack` 실행 → 종료 시 항상 `docker logout ghcr.io`

`bootstrap.sh`는 우분투/데비안 서버에서 다음을 **멱등하게** 수행합니다. 기본값(`--phase=all`)은 `system` + `stack`을 한 번에 실행하며, 수동 실행 시에도 동일하게 동작합니다.

- (`--phase=system` 또는 `all`) 비-root이면 `sudo -n true`로 비대화형 sudo 확인, Docker Engine 및 `docker compose` 플러그인 설치, 현재 사용자 `docker` 그룹 추가
- 현재 Tailscale IPv4 감지 후 `infra/systemd/stelline.service`의 `<USER>`, `<TAILSCALE_IP>` 치환 및 `/etc/systemd/system` 설치/활성화 (서비스는 `.env`와 `.deploy.env`를 함께 `--env-file`로 읽음)
- 사용자 systemd 유닛(`stelline-cafe-chromium.service`, `stelline-cafe-reader.service`)을 `~/.config/systemd/user/`에 설치
- 외부 볼륨 `stelline-ollama` 생성
- `~/StelLine/.env`가 없으면 `infra/env/.env.example`을 복사(`chmod 600`)하고 비밀값 입력 안내, `~/StelLine/.deploy.env`가 없으면 빈 파일(`chmod 600`) 생성
- (`--phase=stack` 또는 `all`) `.env`에 `DB_PASSWORD`와 `TAILSCALE_IP`가 채워져 있으면 `--env-file .env --env-file .deploy.env`로 `docker compose pull` + `up -d`, 모델이 설정되어 있으면 `ollama pull` 실행
- (`--phase=system` 또는 `all`) `INSTALL_WAYDROID=true`이면 binder 지원 확인 → 공식 Waydroid 저장소 설치 → `waydroid init -s GAPPS` → `waydroid-container.service` 시작 → APK 설치 및 알림 리스너 권한 부여 시도

> **부트스트랩 사전 확인과 Compose 필수값**: `bootstrap.sh`는 스택 기동 전에 `.env`의 `DB_PASSWORD`와 `TAILSCALE_IP`만 확인하고, 비어 있으면 스택 기동만 건너뛰고 `.env` 생성/안내 후 정상 종료합니다. 반면 `infra/compose.prod.yml`은 `TAILSCALE_IP` 외에도 `COLLECTOR_API_TOKEN`과 `VISITOR_HASH_SALT`를 `${VAR:?}`로 검사하므로 값이 비어 있으면 Compose 기동이 즉시 실패합니다. 값을 채운 뒤 `Bootstrap Server`를 다시 실행하거나 서버에서 `bash ~/StelLine/infra/scripts/bootstrap.sh --phase=stack`을 재실행합니다.

### 서버에서 직접 실행

```bash
INSTALL_WAYDROID=true \
OLLAMA_MODEL=your-model-name \
ALERT_APP_APK="$HOME/StelLine/apps/alert-app/app/build/outputs/apk/debug/app-debug.apk" \
bash ~/StelLine/infra/scripts/bootstrap.sh
```

## 4. `main` 자동 배포

- 백엔드/웹 워크플로는 `main` 대상 `push`와 `workflow_dispatch`에서만 테스트/빌드 후 GHCR에 `:<GITHUB_SHA>`와 `:latest`를 발행합니다.
- 발행과 배포를 각각 단일 `publish_and_deploy` 잡으로 합치고 서비스별 동시성 그룹(`stelline-backend-release`, `stelline-web-release`, `cancel-in-progress: false`)으로 같은 서비스 배포 잡의 동시 실행을 제한해 서버의 파일 변경 및 Compose 작업을 직렬화합니다.
- 배포 스크립트는 서버의 `~/StelLine/.deploy.env`에 대상 배포 SHA인 `BE_IMAGE_TAG=<sha>` 또는 `FE_IMAGE_TAG=<sha>`를 원자적으로 갱신(임시 파일 작성 후 `mv`)하고, `docker compose --env-file .env --env-file .deploy.env -f infra/compose.prod.yml pull <service>` → `up -d --no-deps <service>`로 컨테이너를 재기동합니다. 이어지는 post-deploy 워크플로 단계에서 헬스체크를 실행해 서비스 응답을 확인하며, 헬스체크가 실패하면 워크플로가 실패하지만 자동 롤백은 수행하지 않습니다.
- 서버 재부팅 후에도 `stelline.service`와 `bootstrap.sh`가 `.deploy.env`를 읽어 마지막 배포 SHA로 기동합니다(`latest`로 되돌아가지 않음).
- 주요 원격 변경 작업(파일 동기화, GHCR 로그인/로그아웃, compose 실행)은 서버의 `flock -w 300 /tmp/stelline-deploy.lock`으로 공통 파일 잠금을 사용해 동시 실행으로 인한 충돌 가능성을 줄입니다.
- `infra/compose.prod.yml`의 서비스 이미지는 `BE_IMAGE_TAG`/`FE_IMAGE_TAG`(기본 `latest`)로 선택하며, 배포 시 `GITHUB_SHA` 태그를 명시해 재현 가능하게 기동합니다.
- `Backend CI/CD`는 `infra/compose.prod.yml`, `infra/monitoring/**`, `apps/backend/ops/naver_browser_reader.py`도 `~/StelLine`에 동기화하고, `stelline-cafe-reader.service`가 활성 상태이면 재시작합니다. `.env`에 `COMPOSE_PROFILES=monitoring`이 설정된 서버에서는 `prometheus`/`grafana`도 함께 `up -d`로 반영한 뒤 `grafana`를 자동 재시작해 갱신된 대시보드/경보 프로비저닝 파일을 다시 읽게 합니다.
- Tailscale SSH가 실패하거나 헬스체크가 실패하면 잡이 실패합니다.

## 5. Waydroid 수동 1회 작업 (중요)

자동화는 Waydroid 초기화, AlertApp APK 설치, 알림 리스너 권한 부여까지만 시도합니다. 아래 작업은 반드시 서버의 그래픽 세션에서 **수동으로 1회** 완료해야 합니다.

1. Waydroid 안에 **네이버 카페 앱 설치**
2. 네이버 계정 **1회 로그인** (로그인 세션 유지)
3. **AlertApp 서버 URL 설정**: `http://<SERVER_TAILSCALE_IP>:8080` (예: `http://100.64.0.10:8080`)으로 입력합니다. **`http://127.0.0.1:8080`을 입력하면 안 됩니다.** Waydroid 컨테이너 내부의 `127.0.0.1`은 운영 서버의 StelLine 백엔드가 아니므로 알림 웹훅이 전달되지 않습니다.
4. **AlertApp `COLLECTOR_API_TOKEN` 설정**: 서버의 `~/StelLine/.env`에 설정된 `COLLECTOR_API_TOKEN`과 같은 값을 AlertApp 설정에 입력하고 저장합니다. 서버에서 토큰을 비워 두면 운영 Compose가 기동되지 않으므로 두 값이 일치해야 알림과 heartbeat 요청이 인증됩니다.
5. **웹훅 전달 확인**: 테스트 알림을 발생시키거나 알림 리스너 권한을 허용한 뒤, 백엔드 로그/DB에서 알림 수신을 확인합니다.

> **디버그 APK 서명 키 주의**: CI가 빌드하는 `app-debug.apk`는 디버그 서명 키로 서명됩니다. 서버에서 다른 디버그 키로 다시 빌드한 APK를 재설치하면 서명 불일치로 `INSTALL_FAILED_UPDATE_INCOMPATIBLE`류 오류가 날 수 있습니다. 이 경우 기존 앱을 제거(`waydroid app remove com.stelline.alert`)한 뒤 다시 설치하고, 알림 리스너 권한과 AlertApp 서버 URL·`COLLECTOR_API_TOKEN`을 다시 설정합니다.

세션이 아직 없으면 스크립트가 설치를 건너뛰고 `waydroid session start` 안내를 출력합니다. 그래픽 원격 접속(예: RDP/VNC/scrcpy 등)으로 Waydroid UI에 접근해 위 작업을 마친 뒤, 필요하면 `ALERT_APP_APK`와 함께 부트스트랩을 다시 실행합니다. `CAFE_ANALYSIS_WORKER_ENABLED=true`는 네이버 카페 로그인과 알림 권한이 준비된 뒤에 켜는 것을 권장합니다.

## 6. 선택: Cafe 브라우저 리더 사전 준비

`CAFE_ARTICLE_BROWSER_URL`/`TOKEN`으로 로그인된 네이버 카페 본문 수집을 켜려면 서버에 아래가 준비되어 있어야 합니다.

- **Chromium (snap)**: `snap install chromium`으로 설치해 `/snap/bin/chromium` 경로가 존재해야 합니다(`stelline-cafe-chromium.service`가 이 경로를 실행).
- **Python `websocket-client`**: `python3 -c 'import websocket'`가 성공해야 합니다(예: `sudo apt-get install -y python3-websocket` 또는 `python3 -m pip install websocket-client`). `stelline-cafe-reader.service`는 `/usr/bin/python3`으로 `naver_browser_reader.py`를 실행합니다.
- **사용자 systemd 유닛 활성화**: 부트스트랩이 `~/.config/systemd/user/`에 유닛을 설치하므로, 서버 계정으로 로그인한 뒤 활성화합니다. 재부팅 후에도 유지하려면 linger를 켭니다.

```bash
systemctl --user daemon-reload
systemctl --user enable --now stelline-cafe-chromium.service
systemctl --user enable --now stelline-cafe-reader.service
sudo loginctl enable-linger "$USER"
```

- `.env`의 `CAFE_ARTICLE_BROWSER_BIND`, `CAFE_ARTICLE_BROWSER_URL`, `CAFE_ARTICLE_BROWSER_CAFE_IDS`, `CAFE_ARTICLE_BROWSER_TOKEN`을 함께 설정하고, 최초 1회 Chromium 프로필에서 네이버 로그인을 완료합니다.

## 7. 네이버 카페 Chromium 프로필 재로그인 운영 절차

전용 Chromium 프로필의 네이버 로그인 세션이 만료되면 리더가 `HTTP 503`과 `{"code": "NAVER_SESSION_EXPIRED", ...}`를 반환하고, 백엔드는 ERROR 로그와 `stelline_naver_session_expired` 메트릭(`1`)을 남깁니다. 이때 아래 순서로 재로그인합니다.

1. **세션 만료 확인**
   ```bash
   journalctl --user -u stelline-cafe-reader.service -n 100 --no-pager | grep "Naver login session expired"
   ```
   백엔드 로그에서도 `Naver browser login session expired while processing cafe analysis job ... Re-login the dedicated Chromium profile.` 메시지를 확인합니다.

2. **리더와 Chromium 중지** (같은 프로필을 동시에 열지 않도록 먼저 중지합니다)
   ```bash
   systemctl --user stop stelline-cafe-reader.service
   systemctl --user stop stelline-cafe-chromium.service
   ```

3. **전용 프로필에서 네이버 다시 로그인**
   서버의 그래픽 세션(VNC/RDP 또는 Tailscale을 통한 원격 데스크톱)에서 아래 명령으로 Chromium을 실행해 네이버 로그인을 완료합니다. 프로필 경로는 `stelline-cafe-chromium.service`의 `--user-data-dir=%h/snap/chromium/common/stelline-cafe-profile`과 **동일해야** 합니다.
   ```bash
   /snap/bin/chromium \
     --user-data-dir="$HOME/snap/chromium/common/stelline-cafe-profile" \
     https://nid.naver.com/nidlogin.login
   ```
   로그인 후 네이버 카페에 정상 접속되는지 확인하고 Chromium 창을 모두 닫습니다. (프로필 잠금 파일이 남지 않도록 완전히 종료합니다.)

4. **서비스 재시작**
   ```bash
   systemctl --user start stelline-cafe-chromium.service
   systemctl --user start stelline-cafe-reader.service
   systemctl --user status stelline-cafe-chromium.service stelline-cafe-reader.service --no-pager
   ```
   Chromium은 `--remote-debugging-port=19222`로 기동되며, 리더는 18782 포트에서 요청을 받습니다.

5. **복구 확인**
   ```bash
   curl -fsS -H "Authorization: Bearer $CAFE_ARTICLE_BROWSER_TOKEN" \
     "http://$CAFE_ARTICLE_BROWSER_BIND:18782/articles/<cafeId>/<articleId>"
   ```
   `503 NAVER_SESSION_EXPIRED` 대신 `200`과 기사 JSON이 반환되어야 합니다. 재로그인 후 **Browser Reader**를 통한 기사 본문 조회가 성공하면 백엔드가 `stelline_naver_session_expired` 게이지를 `0`으로 되돌리고, Grafana의 `Naver Login Session Expired` 경보는 자동으로 해제됩니다(공개 API 조회는 로그인을 요구하지 않으므로 이 게이지를 초기화하지 않습니다). 필요하면 백엔드 로그와 Grafana Alerting 화면에서 해제 상태를 확인합니다.

## 8. Prometheus + Grafana + Discord 경보 설정

모니터링 스택은 `infra/compose.prod.yml`의 `prometheus`(9090)와 `grafana`(3200) 서비스이며 `profiles: ["monitoring"]`로 **명시적으로 옵트인**합니다. `COMPOSE_PROFILES=monitoring`을 설정하지 않은 서버에서는 백엔드 배포/재부팅 시 모니터링 서비스나 필수 비밀값이 요구되지 않습니다. 백엔드는 `/actuator/prometheus`를 공개하고 `stelline_naver_session_expired`(게이지, `NaN`=아직 관측 전, 0=정상, 1=만료)와 `stelline_naver_session_expired_events_total`(누적 만료 감지 횟수) 메트릭을 노출합니다.

1. **Discord Webhook 발급**
   Discord 채널 → **설정 → 연동(Integrations) → Webhook 만들기(New Webhook)** 에서 운영 알림 채널의 Webhook URL을 복사합니다.

2. **`.env` 설정**
   서버의 `~/StelLine/.env`에 아래 값을 채웁니다(`infra/env/.env.example` 참고). `TAILSCALE_IP`는 기존 값 그대로 두면 됩니다.
   ```dotenv
   COMPOSE_PROFILES=monitoring
   GRAFANA_ADMIN_USER=admin
   GRAFANA_ADMIN_PASSWORD=<강력한 비밀번호>
   DISCORD_ALERT_WEBHOOK_URL=https://discord.com/api/webhooks/...
   ```
   `COMPOSE_PROFILES=monitoring`을 켜면 `GRAFANA_ADMIN_PASSWORD`와 `DISCORD_ALERT_WEBHOOK_URL`이 필요하며, `bootstrap.sh`가 스택 기동 전에 두 값이 비어 있는지 검증해 오류로 중단합니다(`infra/compose.prod.yml`에서는 `${VAR:?}` 대신 빈 값 기본값으로 정의됨). 또한 `COMPOSE_PROFILES=monitoring`이 `.env`에 있으므로 재부팅 후 `stelline.service`가 `prometheus`/`grafana`도 자동으로 함께 기동합니다.
   스택을 적용합니다.
   ```bash
   cd ~/StelLine
   docker compose --env-file .env --env-file .deploy.env -f infra/compose.prod.yml up -d prometheus grafana
   ```
   `Backend CI/CD`는 `infra/monitoring/`과 `apps/backend/ops/naver_browser_reader.py`를 서버에 동기화하고, `stelline-cafe-reader.service`가 활성 상태이면 재시작합니다. `COMPOSE_PROFILES=monitoring`이 설정된 서버에서는 배포 시 `prometheus`/`grafana`도 함께 `up -d`로 갱신하고 `grafana`를 자동 재시작합니다. Grafana 프로비저닝 파일(대시보드/경보 규칙 등)을 수동으로 갱신한 경우에도 `restart grafana`가 필요합니다.

3. **접속 확인**
   - Prometheus: `http://<TAILSCALE_IP>:9090` — **Status → Targets**에서 `stelline-backend`가 `UP`인지 확인합니다.
   - Grafana: `http://<TAILSCALE_IP>:3200` — `.env`의 관리자 계정으로 로그인합니다. `StelLine` 폴더의 `Naver Login Session Expired` 규칙과 `discord-ops` contact point/notification policy가 자동 프로비저닝됩니다.
   - 백엔드 메트릭 직접 확인:
     ```bash
     curl -s "http://<TAILSCALE_IP>:8080/actuator/prometheus" | grep stelline_naver_session_expired
     ```
     또는 Prometheus 쿼리에서 `stelline_naver_session_expired`를 실행해 현재 값(`NaN`/0/1)을 확인합니다. 백엔드 재기동 직후처럼 아직 Browser Reader 호출이 없으면 `NaN`이며, 경보 규칙은 `noDataState: KeepLast`로 이전 상태를 유지해 재기동 중 잘못된 해제 알림을 보내지 않습니다.

4. **경보 동작**
   `stelline_naver_session_expired > 0`이 감지되면 `discord-ops`로 한국어 요약/설명 알림이 전송됩니다. 세션 재로그인 후 **Browser Reader**를 통한 정상 기사 수집으로 메트릭이 `0`이 되면 Grafana가 자동으로 해제 알림을 보냅니다(`disableResolveMessage: false`). Discord 경보는 네이버 세션 만료와 수집기 침묵(`Collector Device Silence`)을 포함합니다.

5. **StelLine 운영 대시보드**
   `infra/monitoring/grafana/provisioning/dashboards/`가 Grafana에 `StelLine 운영 대시보드`(`uid: stelline-overview`)를 `StelLine` 폴더에 자동 프로비저닝합니다. 대시보드는 30초마다 갱신되며 다음을 한 화면에서 보여줍니다.

   - 네이버 로그인 세션 상태, AlertApp 리스너 연결 상태, 마지막 heartbeat 경과 시간
   - AI 서버(Ollama) 유휴/분석 중 상태, 분석 대기 큐, 앱 재전송 대기 큐
   - AlertApp 수신/전송 성공/실패 누적 추이와 heartbeat 경과 시간
   - 서버 알림 수신 결과(`enqueued`/`duplicate`/`fallback_search`), 워커 분석 결과(`success`/`session_expired`/`error`)
   - Ollama 호출 수와 평균 응답 시간
   - 방문자 지표 패널(`stelline_visitor_*`): 일별/누적 고유 방문자·조회수·봇 조회수, 시간대별 방문 추이와 기기별 분포
   - JVM 힙 메모리 사용량과 HikariCP PostgreSQL 커넥션 풀 상태

   AlertApp은 연결 시·알림 전송 후·5분 주기로 `POST /api/v1/notifications/heartbeat`에 기기 ID, 리스너 상태, 수신/전송/재전송 카운터를 보고합니다. `Collector Device Silence` 경보 규칙은 `stelline_collector_heartbeat_age_seconds > 1800`(30분)이 지속되면 `severity: warning`으로 Discord에 알립니다. AlertApp 변경 사항은 `apps/alert-app`에서 디버그 APK를 다시 빌드·설치해야 반영됩니다.

   ```bash
   cd apps/alert-app
   ./gradlew assembleDebug
   # 생성 APK: apps/alert-app/app/build/outputs/apk/debug/app-debug.apk
   ```

   서버의 백엔드/모니터링 설정을 갱신한 뒤에는 `docker compose --env-file .env --env-file .deploy.env -f infra/compose.prod.yml up -d backend prometheus grafana`로 반영하고, Grafana 프로비저닝 파일 변경 사항은 `docker compose --env-file .env --env-file .deploy.env -f infra/compose.prod.yml restart grafana`로 재적용합니다.

## 9. 공개 노출 (Cloudflare Tunnel + `public` 프로필)

외부 공개가 필요하면 `COMPOSE_PROFILES=public`(모니터링과 함께 쓰면 `monitoring,public`)을 설정하고 `.env`에 `CLOUDFLARE_TUNNEL_TOKEN`을 채웁니다. `public` 프로필은 내부 전용 `public-proxy`(Nginx, 포트 게시 없음)와 `cloudflared`를 함께 기동합니다.

- Cloudflare Zero Trust → **Networks → Tunnels**에서 터널을 만들고 Public Hostname의 Service 대상을 `http://public-proxy:80`으로 지정합니다.
- `public-proxy`는 `/`, `/_next/static/`, `/favicon.ico`, `/icon.svg`, `/robots.txt`, `/api/v1/timeline-events`(GET/HEAD), `POST /api/v1/visits`와 `/healthz`만 허용하고 나머지는 404로 차단합니다. `/robots.txt`와 `/favicon.ico`는 일반 브라우저·크롤러 요청을 위해 allowlist에 포함되어 있습니다(현재 `apps/web`은 `icon.svg`를 제공). `/admin`, `/api/v1/admin/*`, `/api/v1/notifications/*`, `/api/v1/naver/*`, `/actuator/*`는 계속 Tailscale에서만 접근할 수 있습니다.
- `infra/public-proxy/nginx.conf`는 공개 경로별 요청 속도 제한(`public_page` 10r/s, `public_api` 20r/s, `public_visit` 2r/s, 초과 시 `429`)을 적용하고, HSTS·CSP(Report-Only)·`X-Frame-Options: DENY`·`X-Content-Type-Options: nosniff`·`Referrer-Policy`·`Permissions-Policy` 보안 헤더와 `server_tokens off`를 설정합니다.
- `compose.prod.yml`은 `COLLECTOR_API_TOKEN`이 비어 있으면 `${COLLECTOR_API_TOKEN:?...}` 검증으로 기동을 즉시 실패시킵니다. `SESSION_COOKIE_SECURE`는 기본 `false`(Tailscale 내부 HTTP 관리자 접속 유지용)이며, HTTPS로 직접 서비스할 때만 `true`로 덮어씁니다(`infra/env/.env.example` 참고).
- `Frontend CI/CD`는 `infra/compose.prod.yml`과 `infra/public-proxy/`를 서버에 동기화하며, `public` 프로필이 활성화된 서버에서는 `public-proxy`를 `--force-recreate`로 재생성하고 `cloudflared`를 갱신합니다.
- `bootstrap.sh`는 `monitoring` 프로필의 Grafana/Discord 비밀값과 `public` 프로필의 `CLOUDFLARE_TUNNEL_TOKEN`이 비어 있으면 스택 기동 전에 오류로 중단합니다.
