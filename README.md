# StelLine FE

스텔라이브 팬 타임라인 웹사이트입니다.

## 실행

```shell
npm install
npm run dev
```

브라우저에서 `http://localhost:3000`을 열고, 관리자 화면은
`http://localhost:3000/admin`에서 확인합니다. 프론트의 `/api` 요청은 개발 중
`localhost:8080`의 Spring 서버로 프록시됩니다.

홈은 `PUBLISHED` 일정만 표시하고, 관리자 화면은 백엔드 관리자 API에서 모든
일정을 받아 `DRAFT` 승인, 초안/게시됨 수정, 원문 주소 확인을 제공합니다.
