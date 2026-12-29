#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO_DIR="$(cd "$SCRIPT_DIR/../.." && pwd)"

INSTALL_WAYDROID="${INSTALL_WAYDROID:-false}"
ALERT_APP_APK="${ALERT_APP_APK:-}"
OLLAMA_MODEL="${OLLAMA_MODEL:-}"
PHASE="all"

log() { printf '[bootstrap] %s\n' "$*"; }
warn() { printf '[bootstrap] WARNING: %s\n' "$*" >&2; }
die() { printf '[bootstrap] ERROR: %s\n' "$*" >&2; exit 1; }

while [[ $# -gt 0 ]]; do
  case "$1" in
    --phase=*) PHASE="${1#--phase=}"; shift ;;
    --phase)
      [[ $# -ge 2 ]] || die "--phase requires a value (all|system|stack)"
      PHASE="$2"; shift 2 ;;
    -h|--help)
      printf 'Usage: %s [--phase=all|system|stack]\n' "$0"
      exit 0 ;;
    *)
      die "Unknown argument: $1 (supported: --phase=all|system|stack)" ;;
  esac
done

case "$PHASE" in
  all|system|stack) ;;
  *) die "Invalid --phase value: $PHASE (expected all, system, or stack)" ;;
esac

case "$INSTALL_WAYDROID" in
  true|false) ;;
  *) die "INSTALL_WAYDROID must be 'true' or 'false' (got: $INSTALL_WAYDROID)" ;;
esac

if [[ "$(id -u)" -eq 0 ]]; then
  SUDO=(env)
else
  command -v sudo >/dev/null 2>&1 || die "sudo is required to install system packages and systemd units."
  sudo -n true 2>/dev/null || die "Non-interactive sudo (NOPASSWD) is required for bootstrap. Configure sudoers for $(id -un) first."
  SUDO=(sudo)
fi

TARGET_USER="${SUDO_USER:-$(id -un)}"
[[ "$TARGET_USER" =~ ^[A-Za-z0-9._-]+$ ]] || die "Invalid target username: $TARGET_USER"
if command -v getent >/dev/null 2>&1; then
  TARGET_HOME="$(getent passwd "$TARGET_USER" | cut -d: -f6 || true)"
else
  TARGET_HOME="${HOME:-}"
fi
TARGET_HOME="${TARGET_HOME:-$HOME}"
STELLINE_DIR="${STELLINE_DIR:-$TARGET_HOME/StelLine}"
ENV_FILE="$STELLINE_DIR/.env"
DEPLOY_ENV_FILE="$STELLINE_DIR/.deploy.env"

env_value() {
  local key="$1" file="$2" line="" value=""
  while IFS= read -r line || [[ -n "$line" ]]; do
    line="${line%$'\r'}"
    if [[ "$line" =~ ^[[:space:]]*(export[[:space:]]+)?${key}[[:space:]]*= ]]; then
      value="${line#*=}"
    fi
  done < "$file"
  value="${value#"${value%%[![:space:]]*}"}"
  value="${value%"${value##*[![:space:]]}"}"
  if [[ ${#value} -ge 2 ]]; then
    case "$value" in
      \"*\") value="${value:1:${#value}-2}" ;;
      \'*\') value="${value:1:${#value}-2}" ;;
    esac
  fi
  printf '%s' "$value"
}

ensure_docker_access() {
  if docker info >/dev/null 2>&1; then
    DOCKER=(docker)
  elif "${SUDO[@]}" docker info >/dev/null 2>&1; then
    DOCKER=("${SUDO[@]}" docker)
  else
    die "Docker daemon is not reachable. Run --phase=system first or ensure the docker daemon is running."
  fi
}

system_phase() {
  log "Using STELLINE_DIR=$STELLINE_DIR (repo: $REPO_DIR, user: $TARGET_USER)"

  # -------------------------------------------------------------------------
  # 1. Docker Engine + Compose plugin
  # -------------------------------------------------------------------------
  log "Step 1/5: Ensuring Docker Engine and docker compose plugin are installed"
  if ! command -v docker >/dev/null 2>&1; then
    log "Docker not found; installing Docker Engine via the official convenience script"
    if ! command -v curl >/dev/null 2>&1; then
      "${SUDO[@]}" apt-get update
      "${SUDO[@]}" apt-get install -y ca-certificates curl
    fi
    curl -fsSL https://get.docker.com | "${SUDO[@]}" sh
  fi

  if ! docker compose version >/dev/null 2>&1; then
    log "docker compose plugin not found; installing docker-compose-plugin"
    "${SUDO[@]}" apt-get update
    "${SUDO[@]}" apt-get install -y docker-compose-plugin
  fi

  "${SUDO[@]}" systemctl enable --now docker >/dev/null 2>&1 || \
    "${SUDO[@]}" service docker start >/dev/null 2>&1 || true

  if id -nG "$TARGET_USER" | tr ' ' '\n' | grep -qx docker; then
    log "User $TARGET_USER is already in the docker group"
  else
    "${SUDO[@]}" usermod -aG docker "$TARGET_USER"
    warn "Added $TARGET_USER to the docker group; log out and back in for it to take effect in new shells."
  fi

  ensure_docker_access

  # -------------------------------------------------------------------------
  # 2. Tailscale IP + systemd units
  # -------------------------------------------------------------------------
  log "Step 2/5: Detecting Tailscale IP and installing systemd units"
  command -v tailscale >/dev/null 2>&1 || die "tailscale CLI is required. Install and authenticate Tailscale first."
  TAILSCALE_IP="$(tailscale ip -4 2>/dev/null | head -n1 | tr -d '[:space:]' || true)"
  [[ -n "$TAILSCALE_IP" ]] || die "Could not detect a Tailscale IPv4 address. Is tailscaled running and logged in?"
  [[ "$TAILSCALE_IP" =~ ^[0-9]+\.[0-9]+\.[0-9]+\.[0-9]+$ ]] || die "Unexpected Tailscale IP: $TAILSCALE_IP"
  log "Detected Tailscale IP: $TAILSCALE_IP"

  tmp_unit="$(mktemp)"
  sed -e "s|<USER>|${TARGET_USER}|g" -e "s|<TAILSCALE_IP>|${TAILSCALE_IP}|g" \
    "$REPO_DIR/infra/systemd/stelline.service" > "$tmp_unit"
  "${SUDO[@]}" install -m 0644 "$tmp_unit" /etc/systemd/system/stelline.service
  rm -f "$tmp_unit"

  "${SUDO[@]}" systemctl daemon-reload
  "${SUDO[@]}" systemctl enable stelline.service

  USER_SYSTEMD_DIR="$TARGET_HOME/.config/systemd/user"
  "${SUDO[@]}" install -d -o "$TARGET_USER" -g "$TARGET_USER" -m 0755 "$USER_SYSTEMD_DIR"
  for unit in stelline-cafe-chromium.service stelline-cafe-reader.service; do
    "${SUDO[@]}" install -o "$TARGET_USER" -g "$TARGET_USER" -m 0644 \
      "$REPO_DIR/infra/systemd/$unit" "$USER_SYSTEMD_DIR/$unit"
  done
  if [[ "$(id -un)" == "$TARGET_USER" ]]; then
    systemctl --user daemon-reload >/dev/null 2>&1 || \
      warn "Could not reload the user systemd manager (no active user session). Units are installed in $USER_SYSTEMD_DIR."
  fi

  # -------------------------------------------------------------------------
  # 3. External Ollama volume
  # -------------------------------------------------------------------------
  log "Step 3/5: Ensuring external Docker volume stelline-ollama exists"
  if ! "${DOCKER[@]}" volume inspect stelline-ollama >/dev/null 2>&1; then
    "${DOCKER[@]}" volume create stelline-ollama >/dev/null
  fi

  # -------------------------------------------------------------------------
  # 4. Environment files
  # -------------------------------------------------------------------------
  log "Step 4/5: Ensuring environment files exist"
  install -d -m 0755 "$STELLINE_DIR"
  if [[ ! -f "$STELLINE_DIR/infra/compose.prod.yml" ]]; then
    install -d -m 0755 "$STELLINE_DIR/infra"
    install -m 0644 "$REPO_DIR/infra/compose.prod.yml" "$STELLINE_DIR/infra/compose.prod.yml"
  fi
  if [[ ! -f "$STELLINE_DIR/infra/public-proxy/nginx.conf" ]]; then
    install -d -m 0755 "$STELLINE_DIR/infra/public-proxy"
    install -m 0644 "$REPO_DIR/infra/public-proxy/nginx.conf" "$STELLINE_DIR/infra/public-proxy/nginx.conf"
  fi

  if [[ ! -f "$ENV_FILE" ]]; then
    install -m 0600 "$REPO_DIR/infra/env/.env.example" "$ENV_FILE"
    warn "Created $ENV_FILE from infra/env/.env.example (mode 600)."
    warn "Fill in DB_PASSWORD, TAILSCALE_IP=$TAILSCALE_IP, NAVER_* credentials and other secrets before the stack can start."
  fi

  if [[ ! -f "$DEPLOY_ENV_FILE" ]]; then
    install -m 0600 /dev/null "$DEPLOY_ENV_FILE"
    log "Created empty $DEPLOY_ENV_FILE (deploy workflows pin BE_IMAGE_TAG/FE_IMAGE_TAG here)."
  else
    chmod 600 "$DEPLOY_ENV_FILE" 2>/dev/null || true
  fi
}

setup_waydroid() {
  log "Setting up Waydroid hybrid notification collector"

  if ! command -v waydroid >/dev/null 2>&1; then
    if [[ ! -d /dev/binderfs ]] \
      && ! (command -v modinfo >/dev/null 2>&1 && modinfo binder_linux >/dev/null 2>&1) \
      && ! grep -qw binder /proc/filesystems 2>/dev/null; then
      die "Waydroid requires Linux binder support (binder_linux module or binderfs). Enable binder and re-run."
    fi
    command -v apt-get >/dev/null 2>&1 || die "Waydroid installation requires apt-get (Ubuntu/Debian)."
    log "Installing Waydroid from the official Waydroid apt repository"
    "${SUDO[@]}" apt-get update
    "${SUDO[@]}" apt-get install -y ca-certificates curl lsb-release
    curl -fsSL https://repo.waydro.id | "${SUDO[@]}" bash
    "${SUDO[@]}" apt-get install -y waydroid
  else
    log "Waydroid is already installed"
  fi

  if ! "${SUDO[@]}" test -f /var/lib/waydroid/waydroid.cfg; then
    log "Initializing Waydroid with GAPPS"
    "${SUDO[@]}" waydroid init -s GAPPS
  else
    log "Waydroid is already initialized"
  fi

  "${SUDO[@]}" systemctl enable waydroid-container.service
  "${SUDO[@]}" systemctl start waydroid-container.service

  if [[ -n "$ALERT_APP_APK" ]]; then
    if [[ ! -f "$ALERT_APP_APK" ]]; then
      warn "ALERT_APP_APK was set but not found at $ALERT_APP_APK; skipping APK install."
    else
      session_ready=false
      for ((i = 0; i < 30; i++)); do
        if command -v waydroid >/dev/null 2>&1 \
          && waydroid status 2>/dev/null | grep -qiE 'Session:[[:space:]]*RUNNING'; then
          session_ready=true
          break
        fi
        sleep 1
      done

      if [[ "$session_ready" == true ]]; then
        log "Installing AlertApp APK: $ALERT_APP_APK"
        if ! waydroid app install "$ALERT_APP_APK"; then
          warn "waydroid app install failed. If a previous debug build was installed, uninstall it first (signing key mismatch): waydroid app remove com.stelline.alert"
          warn "Or start a graphical session, run 'waydroid session start', and re-run."
        fi

        log "Attempting to allow the AlertApp notification listener"
        "${SUDO[@]}" waydroid shell cmd notification allow_listener \
          com.stelline.alert/com.stelline.alert.notification.NaverCafeNotificationListener \
          || warn "Could not auto-grant notification listener access; enable it manually in Waydroid Android settings."
      else
        warn "Waydroid session is not RUNNING yet; skipping APK install and listener grant."
        warn "Start a graphical session on the server, run 'waydroid session start', then re-run:"
        warn "  ALERT_APP_APK=$ALERT_APP_APK INSTALL_WAYDROID=true bash $SCRIPT_DIR/bootstrap.sh"
      fi
    fi
  else
    log "ALERT_APP_APK not provided; skipping AlertApp APK installation"
  fi

  warn "MANUAL STEP: Install the Naver Cafe app inside Waydroid and complete the one-time Naver account login."
  warn "MANUAL STEP: Set AlertApp server URL to http://<SERVER_TAILSCALE_IP>:8080 (NOT http://127.0.0.1:8080) and verify webhook delivery."
  warn "The notification listener cannot function until the Naver Cafe app is installed and signed in."
}

stack_phase() {
  log "Using STELLINE_DIR=$STELLINE_DIR (repo: $REPO_DIR, user: $TARGET_USER)"
  ensure_docker_access

  log "Checking environment file and starting the Compose stack"
  if [[ ! -f "$ENV_FILE" ]]; then
    warn "Skipping 'docker compose pull/up': $ENV_FILE does not exist. Run --phase=system first."
    return 0
  fi

  if [[ ! -f "$DEPLOY_ENV_FILE" ]]; then
    install -m 0600 /dev/null "$DEPLOY_ENV_FILE"
  fi
  [[ -f "$STELLINE_DIR/infra/compose.prod.yml" ]] || \
    die "Missing $STELLINE_DIR/infra/compose.prod.yml. Run --phase=system first."

  DB_PASSWORD_VALUE="$(env_value DB_PASSWORD "$ENV_FILE")"
  ENV_TAILSCALE_IP="$(env_value TAILSCALE_IP "$ENV_FILE")"

  if [[ -z "$DB_PASSWORD_VALUE" || -z "$ENV_TAILSCALE_IP" ]]; then
    warn "Skipping 'docker compose pull/up': $ENV_FILE must define non-empty DB_PASSWORD and TAILSCALE_IP."
    warn "Update $ENV_FILE and re-run this script to start StelLine."
    return 0
  fi

  COMPOSE_PROFILES_VALUE="$(env_value COMPOSE_PROFILES "$ENV_FILE")"
  PROFILE_LIST=",${COMPOSE_PROFILES_VALUE//[[:space:]]/},"
  if [[ "$PROFILE_LIST" == *",monitoring,"* ]]; then
    [[ -n "$(env_value GRAFANA_ADMIN_PASSWORD "$ENV_FILE")" ]] || \
      die "COMPOSE_PROFILES includes monitoring but GRAFANA_ADMIN_PASSWORD is empty in $ENV_FILE."
    [[ -n "$(env_value DISCORD_ALERT_WEBHOOK_URL "$ENV_FILE")" ]] || \
      die "COMPOSE_PROFILES includes monitoring but DISCORD_ALERT_WEBHOOK_URL is empty in $ENV_FILE."
  fi
  if [[ "$PROFILE_LIST" == *",public,"* ]]; then
    [[ -n "$(env_value CLOUDFLARE_TUNNEL_TOKEN "$ENV_FILE")" ]] || \
      die "COMPOSE_PROFILES includes public but CLOUDFLARE_TUNNEL_TOKEN is empty in $ENV_FILE."
  fi

  COMPOSE=("${DOCKER[@]}" compose --env-file "$ENV_FILE" --env-file "$DEPLOY_ENV_FILE" -f "$STELLINE_DIR/infra/compose.prod.yml")
  "${COMPOSE[@]}" pull
  "${COMPOSE[@]}" up -d

  local model="${OLLAMA_MODEL:-$(env_value CAFE_ANALYSIS_MODEL "$ENV_FILE")}"
  if [[ -n "$model" ]]; then
    log "Pulling Ollama model: $model"
    "${COMPOSE[@]}" exec -T ollama ollama pull "$model"
  else
    log "No OLLAMA_MODEL or CAFE_ANALYSIS_MODEL configured; skipping Ollama model pull."
  fi
}

case "$PHASE" in
  system)
    system_phase
    if [[ "$INSTALL_WAYDROID" == true ]]; then
      setup_waydroid
    else
      log "INSTALL_WAYDROID=false; skipping Waydroid setup"
    fi
    ;;
  stack)
    stack_phase
    ;;
  all)
    system_phase
    stack_phase
    if [[ "$INSTALL_WAYDROID" == true ]]; then
      setup_waydroid
    else
      log "INSTALL_WAYDROID=false; skipping Waydroid setup"
    fi
    ;;
esac

log "Bootstrap complete (phase=$PHASE)."
