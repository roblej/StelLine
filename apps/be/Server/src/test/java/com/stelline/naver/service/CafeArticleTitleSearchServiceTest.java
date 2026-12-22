package com.stelline.naver.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import org.springframework.web.util.UriComponentsBuilder;

import com.stelline.naver.config.NaverSearchProperties;
import com.stelline.naver.exception.NaverCredentialsMissingException;

class CafeArticleTitleSearchServiceTest {

    private static final String SEARCH_URL =
            "https://naverapihub.apigw.ntruss.com/search/v1/cafearticle";
    private static final String TARGET_CAFE_URL =
            "https://cafe.naver.com/tteokbokk1";
    private static final Instant SEARCHED_AT =
            Instant.parse("2026-07-26T08:00:00Z");

    private MockRestServiceServer server;
    private CafeArticleTitleSearchService service;

    @BeforeEach
    void setUp() {
        var builder = RestClient.builder();
        server = MockRestServiceServer.bindTo(builder).build();
        var properties = properties("client-id", "client-secret");

        service = new CafeArticleTitleSearchService(
                builder.build(),
                properties,
                Clock.fixed(SEARCHED_AT, ZoneOffset.UTC)
        );
    }

    @Test
    void findsExactNormalizedTitleOnlyInsideTargetCafe() {
        String query = "새 굿즈 & 이벤트";

        server.expect(request -> {
                    var requestUri = request.getURI();
                    var params = UriComponentsBuilder.fromUri(requestUri)
                            .build()
                            .getQueryParams();

                    assertThat(requestUri.getPath())
                            .isEqualTo("/search/v1/cafearticle");
                    assertThat(URLDecoder.decode(
                            params.getFirst("query"),
                            StandardCharsets.UTF_8
                    )).isEqualTo(query);
                    assertThat(params.getFirst("display")).isEqualTo("100");
                    assertThat(params.getFirst("start")).isEqualTo("1");
                    assertThat(params.getFirst("sort")).isEqualTo("date");
                })
                .andExpect(header("X-NCP-APIGW-API-KEY-ID", "client-id"))
                .andExpect(header("X-NCP-APIGW-API-KEY", "client-secret"))
                .andRespond(withSuccess("""
                        {
                          "items": [
                            {
                              "title": "<b>새 굿즈</b> &amp; 이벤트",
                              "link": "https://cafe.naver.com/another/1",
                              "description": "다른 카페 글",
                              "cafename": "다른 카페",
                              "cafeurl": "https://cafe.naver.com/another"
                            },
                            {
                              "title": "  <b>새 굿즈</b> &amp;   이벤트  ",
                              "link": "https://cafe.naver.com/tteokbokk1/1044141",
                              "description": "<b>기간</b> 안내입니다.",
                              "cafename": "스텔라이브",
                              "cafeurl": "https://cafe.naver.com/tteokbokk1/"
                            }
                          ]
                        }
                        """, MediaType.parseMediaType("text/plain;charset=UTF-8")));

        var result = service.searchExactTitle(query);

        assertThat(result.normalizedQueryTitle()).isEqualTo(query);
        assertThat(result.searchedAt()).isEqualTo(SEARCHED_AT);
        assertThat(result.candidates()).hasSize(1);
        assertThat(result.candidates().getFirst().title()).isEqualTo(query);
        assertThat(result.exactMatch()).isNotNull();
        assertThat(result.exactMatch().title()).isEqualTo(query);
        assertThat(result.exactMatch().link())
                .isEqualTo("https://cafe.naver.com/tteokbokk1/1044141");
        assertThat(result.exactMatch().description()).isEqualTo("기간 안내입니다.");
        server.verify();
    }

    @Test
    void returnsCandidatesButNoExactMatchForSimilarTitle() {
        server.expect(request -> {
                })
                .andRespond(withSuccess("""
                        {
                          "items": [
                            {
                              "title": "새 굿즈 이벤트 추가 안내",
                              "link": "https://cafe.naver.com/tteokbokk1/2",
                              "description": "",
                              "cafename": "스텔라이브",
                              "cafeurl": "https://cafe.naver.com/tteokbokk1"
                            }
                          ]
                        }
                        """, MediaType.APPLICATION_JSON));

        var result = service.searchExactTitle("새 굿즈 이벤트");

        assertThat(result.exactMatch()).isNull();
        assertThat(result.candidates())
                .singleElement()
                .satisfies(candidate -> assertThat(candidate.exactTitleMatch()).isFalse());
        server.verify();
    }

    @Test
    void handlesEmptyNaverItemsAsNoMatch() {
        server.expect(request -> {
                })
                .andRespond(withSuccess("{}", MediaType.APPLICATION_JSON));

        var result = service.searchExactTitle("검색되지 않은 제목");

        assertThat(result.exactMatch()).isNull();
        assertThat(result.candidates()).isEmpty();
        server.verify();
    }

    @Test
    void stillFindsExactMatchAfterTenReturnedCandidates() {
        String similarItems = IntStream.range(0, 10)
                .mapToObj(index -> """
                        {
                          "title": "유사 제목 %d",
                          "link": "https://cafe.naver.com/tteokbokk1/%d",
                          "description": "",
                          "cafename": "스텔라이브",
                          "cafeurl": "https://cafe.naver.com/tteokbokk1"
                        }
                        """.formatted(index, index))
                .collect(Collectors.joining(","));
        String body = """
                {
                  "items": [
                    %s,
                    {
                      "title": "정확한 제목",
                      "link": "https://cafe.naver.com/tteokbokk1/11",
                      "description": "",
                      "cafename": "스텔라이브",
                      "cafeurl": "https://cafe.naver.com/tteokbokk1"
                    }
                  ]
                }
                """.formatted(similarItems);

        server.expect(request -> {
                })
                .andRespond(withSuccess(body, MediaType.APPLICATION_JSON));

        var result = service.searchExactTitle("정확한 제목");

        assertThat(result.candidates()).hasSize(10);
        assertThat(result.exactMatch()).isNotNull();
        assertThat(result.exactMatch().link())
                .isEqualTo("https://cafe.naver.com/tteokbokk1/11");
        server.verify();
    }

    @Test
    void rejectsSearchWhenCredentialsAreMissing() {
        var missingCredentialsService = new CafeArticleTitleSearchService(
                RestClient.create(),
                properties("", ""),
                Clock.fixed(SEARCHED_AT, ZoneOffset.UTC)
        );

        assertThatThrownBy(() -> missingCredentialsService.searchExactTitle("제목"))
                .isInstanceOf(NaverCredentialsMissingException.class);
    }

    @Test
    void normalizesUnicodeHtmlAndWhitespace() {
        assertThat(CafeArticleTitleSearchService.normalizeText(
                "  <b>Ａ</b>&nbsp;\n 이벤트  "
        )).isEqualTo("A 이벤트");
    }

    @Test
    void stripsAsciiEllipsisFromSearchQueryAndMatchesFullTitlePrefix() {
        server.expect(request -> {
                    var params = UriComponentsBuilder.fromUri(request.getURI())
                            .build()
                            .getQueryParams();
                    assertThat(URLDecoder.decode(params.getFirst("query"), StandardCharsets.UTF_8))
                            .isEqualTo("새 굿즈 이벤트");
                })
                .andRespond(withSuccess("""
                        {
                          "items": [
                            {
                              "title": "새 굿즈 이벤트 사전 예약 안내",
                              "link": "https://cafe.naver.com/tteokbokk1/1044200",
                              "description": "",
                              "cafename": "스텔라이브",
                              "cafeurl": "https://cafe.naver.com/tteokbokk1"
                            }
                          ]
                        }
                        """, MediaType.APPLICATION_JSON));

        var result = service.searchExactTitle("새 굿즈 이벤트...");

        assertThat(result.exactMatch()).isNotNull();
        assertThat(result.exactMatch().title()).isEqualTo("새 굿즈 이벤트 사전 예약 안내");
        assertThat(result.exactMatch().exactTitleMatch()).isTrue();
        server.verify();
    }

    @Test
    void stripsUnicodeEllipsisFromSearchQueryAndMatchesFullTitlePrefix() {
        server.expect(request -> {
                    var params = UriComponentsBuilder.fromUri(request.getURI())
                            .build()
                            .getQueryParams();
                    assertThat(URLDecoder.decode(params.getFirst("query"), StandardCharsets.UTF_8))
                            .isEqualTo("새 굿즈 이벤트");
                })
                .andRespond(withSuccess("""
                        {
                          "items": [
                            {
                              "title": "새 굿즈 이벤트 사전 예약 안내",
                              "link": "https://cafe.naver.com/tteokbokk1/1044201",
                              "description": "",
                              "cafename": "스텔라이브",
                              "cafeurl": "https://cafe.naver.com/tteokbokk1"
                            }
                          ]
                        }
                        """, MediaType.APPLICATION_JSON));

        var result = service.searchExactTitle("새 굿즈 이벤트…");

        assertThat(result.exactMatch()).isNotNull();
        assertThat(result.exactMatch().link()).isEqualTo("https://cafe.naver.com/tteokbokk1/1044201");
        server.verify();
    }

    @Test
    void prefersExactMatchOverPrefixMatchForTruncatedQuery() {
        server.expect(request -> {
                })
                .andRespond(withSuccess("""
                        {
                          "items": [
                            {
                              "title": "새 굿즈... 추가 안내",
                              "link": "https://cafe.naver.com/tteokbokk1/201",
                              "description": "",
                              "cafename": "스텔라이브",
                              "cafeurl": "https://cafe.naver.com/tteokbokk1"
                            },
                            {
                              "title": "새 굿즈...",
                              "link": "https://cafe.naver.com/tteokbokk1/202",
                              "description": "",
                              "cafename": "스텔라이브",
                              "cafeurl": "https://cafe.naver.com/tteokbokk1"
                            }
                          ]
                        }
                        """, MediaType.APPLICATION_JSON));

        var result = service.searchExactTitle("새 굿즈...");

        assertThat(result.exactMatch()).isNotNull();
        assertThat(result.exactMatch().link()).isEqualTo("https://cafe.naver.com/tteokbokk1/202");
        server.verify();
    }

    @Test
    void doesNotPrefixMatchArbitraryTitlesWhenQueryIsOnlyEllipsis() {
        server.expect(request -> {
                    var params = UriComponentsBuilder.fromUri(request.getURI())
                            .build()
                            .getQueryParams();
                    assertThat(URLDecoder.decode(params.getFirst("query"), StandardCharsets.UTF_8))
                            .isEqualTo("...");
                })
                .andRespond(withSuccess("""
                        {
                          "items": [
                            {
                              "title": "임의의 공지 제목",
                              "link": "https://cafe.naver.com/tteokbokk1/301",
                              "description": "",
                              "cafename": "스텔라이브",
                              "cafeurl": "https://cafe.naver.com/tteokbokk1"
                            }
                          ]
                        }
                        """, MediaType.APPLICATION_JSON));

        var result = service.searchExactTitle("...");

        assertThat(result.exactMatch()).isNull();
        assertThat(result.candidates())
                .singleElement()
                .satisfies(candidate -> assertThat(candidate.exactTitleMatch()).isFalse());
        server.verify();
    }

    private NaverSearchProperties properties(String clientId, String clientSecret) {
        return new NaverSearchProperties(
                clientId,
                clientSecret,
                SEARCH_URL,
                TARGET_CAFE_URL,
                100
        );
    }
}
