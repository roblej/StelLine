package com.stelline.naver.service;

import java.util.Optional;
import java.util.regex.Pattern;

import tools.jackson.databind.JsonNode;
import com.stelline.naver.dto.CafeArticleDetail;
import com.stelline.naver.exception.NaverSearchException;

import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.util.HtmlUtils;

@Service
public class NaverCafeArticleDetailService {

    private static final Pattern BLOCK_TAG =
            Pattern.compile("(?i)<\\s*/?\\s*(p|div|br|li|tr|h[1-6])[^>]*>");
    private static final Pattern TAG = Pattern.compile("(?s)<[^>]+>");

    private final RestClient restClient;

    public NaverCafeArticleDetailService(RestClient naverRestClient) {
        this.restClient = naverRestClient;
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
            if (response == null) {
                return Optional.empty();
            }
            JsonNode article = response.at("/result/article");
            if (article.isMissingNode()) {
                return Optional.empty();
            }
            String body = text(article, "contentHtml");
            if (body == null || body.isBlank()) {
                return Optional.empty();
            }
            String title = text(article, "subject");
            JsonNode writer = article.path("writer");
            String author = writer.path("nick").asText(null);
            return Optional.of(new CafeArticleDetail(
                    articleId,
                    title,
                    htmlToText(body),
                    author
            ));
        } catch (HttpClientErrorException.Unauthorized exception) {
            // The public list can contain member-only articles. Treat those as
            // unavailable source text instead of failing the whole backfill.
            return Optional.empty();
        } catch (RestClientException exception) {
            throw new NaverSearchException(exception);
        }
    }

    private String text(JsonNode node, String field) {
        JsonNode value = node.path(field);
        return value.isMissingNode() || value.isNull() ? null : value.asText(null);
    }

    private String htmlToText(String html) {
        String withLineBreaks = BLOCK_TAG.matcher(html).replaceAll("\n");
        String withoutTags = TAG.matcher(withLineBreaks).replaceAll("");
        return HtmlUtils.htmlUnescape(withoutTags)
                .replace("\u200b", "")
                .replaceAll("[ \\t]+", " ")
                .replaceAll("\\n{3,}", "\n\n")
                .trim();
    }
}
