# StelLine Web

스텔라이브의 굿즈 판매·오프라인 행사·음원 발매 등 공식 공지 기반의 기간성 일정을 보여주는 Next.js 타임라인과 관리자 화면입니다.

## 로컬 실행

Node.js 22와 실행 중인 [StelLine 백엔드](../backend/README.md)가 필요합니다. 명령은 `apps/web` 디렉터리에서 실행합니다.

```shell
cd apps/web
npm ci
npm run dev
```

- 공개 타임라인은 `http://localhost:3000`에서 확인합니다.
- 관리자 화면은 `http://localhost:3000/admin`에서 확인합니다.
- `/api` 요청은 Next.js가 기본값인 `http://localhost:8080`으로 전달합니다.
  백엔드 주소가 다르면 `BACKEND_URL`을 설정합니다.

## 타임라인과 관리자 화면

- 공개 타임라인에는 게시된 일정만 표시됩니다. 카테고리별 색상으로 구분하며, PC에서는 클릭, 모바일에서는 터치로 일정 상세를 열 수 있습니다. 원문 아이콘은 네이버 카페 게시글로 연결됩니다.
- 관리자는 초안을 원문 공지와 대조해 검수하고, 일정을 수정한 뒤 승인하거나 반려할 수 있습니다. 이미 게시된 일정은 **철회**로 반려 상태로 전환해 공개 타임라인에서 내릴 수 있습니다.
- 날짜와 시간은 따로 입력합니다. 시작일이나 종료일의 연월일만 입력하면 `Asia/Seoul`(KST) 자정(`00:00`)이 적용됩니다. 시간을 직접 입력하면 입력한 값으로 저장합니다. 종료 날짜는 비워둘 수 있습니다.

## 빌드와 배포

로컬에서 `npm run build`로 빌드를 확인하고, `npm start`로 빌드 결과를 실행합니다. 서버의 Docker 이미지는 내부 백엔드 주소 `http://backend:8080`을 사용합니다.

`infra/compose.prod.yml`의 `frontend`는 `image:`만 정의하므로 운영 서버에서는 이미지를 내려받아 재기동합니다. `main` 푸시 시 `Frontend CI/CD`가 GHCR에 이미지를 발행하고 운영 서버에 자동 배포하므로, 수동 갱신이 필요할 때만 저장소 루트에서 아래 명령을 실행합니다.

```shell
docker compose --env-file .env --env-file .deploy.env -f infra/compose.prod.yml pull frontend
docker compose --env-file .env --env-file .deploy.env -f infra/compose.prod.yml up -d --no-deps frontend
```

Compose는 프론트엔드를 Tailscale IP의 `3100` 포트에 연결합니다.
