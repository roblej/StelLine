package com.stelline.naver.service;

import java.net.http.HttpClient;
import java.time.Duration;
import java.util.Optional;
import java.util.regex.Pattern;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import com.stelline.naver.dto.CafeArticleDetail;
import com.stelline.naver.exception.NaverSearchException;
import com.stelline.naver.exception.NaverSessionExpiredException;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.util.HtmlUtils;

@Service
public class NaverCafeArticleDetailService {

    private static final Pattern BLOCK_TAG =
            Pattern.compile("(?i)<\\s*/?\\s*(p|div|br|li|tr|h[1-6])[^>]*>");
    private static final Pattern TAG = Pattern.compile("(?s)<[^>]+>");
    private static final Pattern INVISIBLE = Pattern.compile("\\p{Cf}+");
    private static final Pattern HORIZONTAL_SPACE = Pattern.compile("[ \\t\\p{Zs}]+");

    private final RestClient restClient;
    private final RestClient browser;
    private final String browserToken;
    private final JsonMapper jsonMapper;
    private final NaverSessionMetrics sessionMetrics;

    public NaverCafeArticleDetailService(
            RestClient naverRestClient,
            JsonMapper jsonMapper,
            NaverSessionMetrics sessionMetrics,
            @Value("${stelline.analysis.browser-url:}") String browserUrl,
            @Value("${stelline.analysis.browser-token:}") String browserToken
    ) {
        this.restClient = naverRestClient;
        this.browserToken = browserToken;
        this.jsonMapper = jsonMapper;
        this.sessionMetrics = sessionMetrics;
        if (browserUrl.isBlank()) {
            browser = null;
        } else {
            if (browserToken.isBlank()) {
                throw new IllegalArgumentException("Cafe article browser token is required");
            }
            var factory = new JdkClientHttpRequestFactory(
                    HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build());
            factory.setReadTimeout(Duration.ofSeconds(20));
            browser = RestClient.builder().baseUrl(browserUrl).requestFactory(factory).build();
        }
    }

    public Optional<CafeArticleDetail> fetch(long cafeId, long articleId) {
        try {
            JsonNode response = restClient.get()
                    .uri("https://apis.naver.com/cafe-web/cafe-articleapi/v2.1/cafes/"
                            + cafeId + "/articles/" + articleId
                            + "?query=&boardType=L&useCafeId=true&requestFrom=A")
                    .header("User-Agent", "StelLine-Server/0.0.1")
                    .retrieve()
                    .body(JsonNode.class);
            return articleFrom(response, articleId);
        } catch (HttpClientErrorException.Unauthorized | HttpClientErrorException.Forbidden exception) {
            return readWithBrowser(cafeId, articleId);
        } catch (RestClientException exception) {
            throw new NaverSearchException(exception);
        }
    }

    private Optional<CafeArticleDetail> readWithBrowser(long cafeId, long articleId) {
        if (browser == null) {
            return Optional.empty();
        }
        try {
            JsonNode response = browser.get()
                    .uri("/articles/{cafeId}/{articleId}", cafeId, articleId)
                    .headers(headers -> headers.setBearerAuth(browserToken))
                    .retrieve()
                    .body(JsonNode.class);
            var article = articleFrom(response, articleId);
            article.ifPresent(ignored -> sessionMetrics.recordHealthy());
            return article;
        } catch (HttpServerErrorException.ServiceUnavailable exception) {
            if (isSessionExpired(exception.getResponseBodyAsString())) {
                sessionMetrics.recordExpired();
                throw new NaverSessionExpiredException();
            }
            throw new NaverSearchException(exception);
        } catch (HttpClientErrorException.NotFound exception) {
            return Optional.empty();
        } catch (RestClientException exception) {
            throw new NaverSearchException(exception);
        }
    }

    private boolean isSessionExpired(String body) {
        if (body == null || body.isBlank()) {
            return false;
        }
        try {
            JsonNode payload = jsonMapper.readTree(body);
            return "NAVER_SESSION_EXPIRED".equals(payload.path("code").asText(null));
        } catch (RuntimeException exception) {
            return false;
        }
    }

    private Optional<CafeArticleDetail> articleFrom(JsonNode response, long articleId) {
        if (response == null) {
            return Optional.empty();
        }
        JsonNode article = response.at("/result/article");
        String body = text(article, "contentHtml");
        if (body == null || body.isBlank()) {
            return Optional.empty();
        }
        return Optional.of(new CafeArticleDetail(
                articleId,
                text(article, "subject"),
                htmlToText(body),
                article.path("writer").path("nick").asText(null)
        ));
    }

    private String text(JsonNode node, String field) {
        JsonNode value = node.path(field);
        return value.isMissingNode() || value.isNull() ? null : value.asText(null);
    }

    private String htmlToText(String html) {
        String withLineBreaks = BLOCK_TAG.matcher(html).replaceAll("\n");
        String withoutTags = TAG.matcher(withLineBreaks).replaceAll("");
        String unescaped = HtmlUtils.htmlUnescape(withoutTags);
        String visible = INVISIBLE.matcher(unescaped).replaceAll("");
        String spaced = HORIZONTAL_SPACE.matcher(visible).replaceAll(" ");
        return spaced
                .replaceAll("\\n{3,}", "\n\n")
                .trim();
    }
}
