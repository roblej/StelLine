package com.stelline.naver.service;

import java.text.Normalizer;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.regex.Pattern;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.util.HtmlUtils;

import com.stelline.naver.config.NaverSearchProperties;
import com.stelline.naver.dto.CafeArticleCandidate;
import com.stelline.naver.dto.CafeArticleSearchResult;
import com.stelline.naver.dto.NaverCafeSearchResponse;
import com.stelline.naver.dto.NaverCafeSearchResponse.Item;
import com.stelline.naver.exception.NaverCredentialsMissingException;
import com.stelline.naver.exception.NaverSearchException;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

@Service
public class CafeArticleTitleSearchService {

    private static final Logger log =
            LoggerFactory.getLogger(CafeArticleTitleSearchService.class);
    private static final JsonMapper JSON_MAPPER = JsonMapper.builder().build();
    private static final Pattern HTML_TAG = Pattern.compile("<[^>]+>");
    private static final Pattern WHITESPACE = Pattern.compile("\\s+");
    private static final int MAX_RETURNED_CANDIDATES = 10;

    private final RestClient restClient;
    private final NaverSearchProperties properties;
    private final Clock clock;

    @Autowired
    public CafeArticleTitleSearchService(
            RestClient naverRestClient,
            NaverSearchProperties properties
    ) {
        this(naverRestClient, properties, Clock.systemUTC());
    }

    CafeArticleTitleSearchService(
            RestClient restClient,
            NaverSearchProperties properties,
            Clock clock
    ) {
        this.restClient = restClient;
        this.properties = properties;
        this.clock = clock;
    }

    public CafeArticleSearchResult searchExactTitle(String queryTitle) {
        requireCredentials();

        String normalizedQuery = normalizeText(queryTitle);
        String truncatedPrefix = truncatedPrefix(normalizedQuery);
        String searchQuery = truncatedPrefix != null ? truncatedPrefix : queryTitle;
        NaverCafeSearchResponse response = requestNaver(searchQuery);
        List<Item> items = response == null || response.items() == null
                ? List.of()
                : response.items();

        List<CafeArticleCandidate> allTargetCafeCandidates = items.stream()
                .filter(Objects::nonNull)
                .filter(item -> isTargetCafe(item.cafeurl()))
                .map(item -> toCandidate(item, normalizedQuery, truncatedPrefix))
                .toList();

        CafeArticleCandidate exactMatch = allTargetCafeCandidates.stream()
                .filter(candidate -> candidate.title().equals(normalizedQuery))
                .findFirst()
                .orElseGet(() -> allTargetCafeCandidates.stream()
                        .filter(CafeArticleCandidate::exactTitleMatch)
                        .findFirst()
                        .orElse(null));
        List<CafeArticleCandidate> candidates = allTargetCafeCandidates.stream()
                .limit(MAX_RETURNED_CANDIDATES)
                .toList();

        return new CafeArticleSearchResult(
                queryTitle,
                normalizedQuery,
                properties.targetCafeUrl(),
                exactMatch,
                candidates,
                Instant.now(clock)
        );
    }

    private NaverCafeSearchResponse requestNaver(String queryTitle) {
        try {
            String responseBody = restClient.get()
                    .uri(properties.searchUrl(), uriBuilder -> uriBuilder
                            .queryParam("query", queryTitle)
                            .queryParam("display", properties.display())
                            .queryParam("start", 1)
                            .queryParam("sort", "date")
                            .build())
                    .header("X-NCP-APIGW-API-KEY-ID", properties.clientId())
                    .header("X-NCP-APIGW-API-KEY", properties.clientSecret())
                    .retrieve()
                    .body(String.class);

            if (!StringUtils.hasText(responseBody)) {
                return new NaverCafeSearchResponse(List.of());
            }
            return JSON_MAPPER.readValue(responseBody, NaverCafeSearchResponse.class);
        } catch (JacksonException | RestClientException exception) {
            log.warn("NAVER API HUB request failed: {}", exception.getMessage());
            throw new NaverSearchException(exception);
        }
    }

    private CafeArticleCandidate toCandidate(
            Item item,
            String normalizedQuery,
            String truncatedPrefix
    ) {
        String title = normalizeText(item.title());
        boolean matched = title.equals(normalizedQuery)
                || (truncatedPrefix != null && title.startsWith(truncatedPrefix));
        return new CafeArticleCandidate(
                title,
                item.link(),
                normalizeText(item.description()),
                normalizeText(item.cafename()),
                item.cafeurl(),
                matched
        );
    }

    static String truncatedPrefix(String normalizedQuery) {
        if (normalizedQuery == null || !normalizedQuery.endsWith("...")) {
            return null;
        }
        String prefix = normalizedQuery.substring(0, normalizedQuery.length() - 3).stripTrailing();
        return prefix.isEmpty() ? null : prefix;
    }

    private boolean isTargetCafe(String cafeUrl) {
        return canonicalCafeUrl(cafeUrl).equals(canonicalCafeUrl(properties.targetCafeUrl()));
    }

    private String canonicalCafeUrl(String value) {
        if (value == null) {
            return "";
        }
        return value.strip()
                .replaceFirst("/+$", "")
                .toLowerCase(Locale.ROOT);
    }

    static String normalizeText(String value) {
        if (value == null) {
            return "";
        }

        String withoutTags = HTML_TAG.matcher(value).replaceAll("");
        String unescaped = HtmlUtils.htmlUnescape(withoutTags);
        String normalized = Normalizer.normalize(unescaped, Normalizer.Form.NFKC);
        return WHITESPACE.matcher(normalized).replaceAll(" ").strip();
    }

    private void requireCredentials() {
        if (!StringUtils.hasText(properties.clientId())
                || !StringUtils.hasText(properties.clientSecret())) {
            throw new NaverCredentialsMissingException();
        }
    }
}
