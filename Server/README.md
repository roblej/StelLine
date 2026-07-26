# StelLine Server

Android 알림에서 추출한 게시글 제목으로 스텔라이브 네이버 카페의 공개 검색
결과를 조회하고, 카페 URL과 정규화된 제목이 모두 같은 글을 찾는 Spring Boot
기술 검증 서버다.

## 동작 범위

1. Android 앱이 알림 작성자가 `스텔라이브`인지 확인한다.
2. Android 앱이 수집 payload를 서버의 알림 수신 API로 전달한다.
3. 서버가 네이버 카페글 검색 API를 최신순으로 최대 100건 조회한다.
4. `.env`의 `NAVER_TARGET_CAFE_URL`에 설정한 카페 결과만 남긴다.
5. HTML 강조 태그, HTML 엔티티, 유니코드 형식, 연속 공백을 정리한 제목이
   정확히 일치하면 `exactMatch`로 반환한다.

네이버 공개 검색 응답에는 작성자 정보가 없으므로 서버는 작성자가
`스텔라이브`인지 검증하지 않는다.

## 준비

NAVER Cloud Platform의 NAVER API HUB 애플리케이션에서 검색 API를 사용할 수
있도록 설정하고 클라이언트 ID와 시크릿을 `Server/.env`에 입력한다.

```dotenv
NAVER_CLIENT_ID=발급받은-클라이언트-ID
NAVER_CLIENT_SECRET=발급받은-클라이언트-시크릿
NAVER_TARGET_CAFE_URL=https://cafe.naver.com/your-cafe-id
```

서버는 시작할 때 이 파일을 자동으로 읽는다. `.env`는 Git 추적에서 제외되므로
인증값을 저장소에 커밋하지 않는다.

## 실행

Java 21이 필요하다.

```shell
cd Server
./gradlew bootRun
```

헬스 체크:

```shell
curl http://localhost:8080/actuator/health
```

제목 검색:

```shell
curl --get 'http://localhost:8080/api/v1/naver/cafe-articles/exact-match' \
  --data-urlencode 'title=게시글 제목'
```

Android 알림 수신 및 검색 트리거:

```shell
curl 'http://localhost:8080/api/v1/notifications/naver-cafe' \
  --header 'Content-Type: application/json' \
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

실제 네이버 카페 알림은 `title`에 카페명, `text` 또는 `bigText`에
`작성자님의 새글: 게시글 제목` 형식이 들어온다. 서버는 이 형식에서 게시글
제목을 추출해 기존 제목 검색 서비스에 전달한다. 응답의
`searchResult.exactMatch`에서 정확히 일치한 게시글을 확인할 수 있다. 제목을
추출할 수 없는 알림은 네이버 API를 호출하지 않고 `400`을 반환한다.

일치한 글이 있으면 `exactMatch`에 링크가 포함된다.

```json
{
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
}
```

검색은 성공했지만 정확히 일치하는 글이 없으면 `exactMatch`는 `null`이다.
인증값이 없으면 `503`, 네이버 API 호출이 실패하면 `502`, 제목이 비어 있거나
200자를 초과하면 `400`을 반환한다.

## 검증

```shell
./gradlew test
./gradlew build
```

테스트는 실제 네이버 인증값 없이 모의 응답으로 다음을 검증한다.

- 대상 카페 결과만 선택
- HTML 및 공백을 정규화한 정확한 제목 비교
- 다른 카페의 같은 제목 제외
- 유사 제목을 정확한 일치로 오인하지 않음
- 검색 결과 없음, 인증값 없음, 잘못된 요청 처리

## 한계

- 네이버 검색 색인에 아직 반영되지 않았거나 공개 검색에서 제외된 글은 찾지
  못할 수 있다.
- 현재 제목 추출 규칙은 실기기에서 확인한
  `작성자님의 새글: 게시글 제목` 형식을 기준으로 한다. 네이버 앱의 알림 문구가
  바뀌면 추출 규칙을 함께 조정해야 한다.
- `exactMatch: null`은 해당 게시글이 존재하지 않는다는 증거가 아니다.
- 작성자 검증은 Android 알림 수집 단계에서 해야 한다.
- 알림 수신 API의 기기 인증, 요청 서명, 서버 측 중복 제거는 아직 구현하지 않았다.
- 검색 API 호출량 제한과 운영 정책을 따라야 한다.
- 검색 누락 시 네이버 카페 앱의 공유 버튼을 자동 조작하는 대체 경로는 아직
  구현하지 않았다.
