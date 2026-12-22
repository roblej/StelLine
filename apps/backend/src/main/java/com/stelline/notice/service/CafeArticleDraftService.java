package com.stelline.notice.service;

import java.time.Instant;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.web.util.HtmlUtils;

import com.stelline.naver.dto.CafeArticleCandidate;
import com.stelline.notice.dto.StoredCafeArticle;
import com.stelline.notice.exception.InvalidCafeArticleLinkException;

@Service
public class CafeArticleDraftService {

    private static final Pattern QUERY_ARTICLE_ID =
            Pattern.compile("(?i)(?:[?&])articleid=(\\d+)(?:[&#]|$)");
    private static final Pattern PATH_ARTICLE_ID =
            Pattern.compile("/(\\d+)(?:[/?#]|$)");

    private final CafeArticleDraftPersistence persistence;

    public CafeArticleDraftService(CafeArticleDraftPersistence persistence) {
        this.persistence = persistence;
    }

    public StoredCafeArticle saveDraftIfAbsent(
            CafeArticleCandidate candidate,
            Instant discoveredAt
    ) {
        long articleId = extractArticleId(candidate.link());
        try {
            return persistence.createOrFind(articleId, candidate, discoveredAt);
        } catch (DataIntegrityViolationException exception) {
            return persistence.findStored(articleId)
                    .orElseThrow(() -> exception);
        }
    }

    public StoredCafeArticle saveBackfillDraftIfAbsent(
            long articleId,
            String sourceUrl,
            String sourceTitle,
            String sourceDescription,
            Instant sourcePublishedAt,
            String authorName,
            Instant discoveredAt
    ) {
        return persistence.createOrEnrichBackfill(
                articleId,
                sourceUrl,
                sourceTitle,
                sourceDescription,
                sourcePublishedAt,
                authorName,
                discoveredAt
        );
    }

    public long articleIdFromLink(String link) {
        return extractArticleId(link);
    }

    static long extractArticleId(String link) {
        String normalizedLink = HtmlUtils.htmlUnescape(link == null ? "" : link);

        Matcher queryMatcher = QUERY_ARTICLE_ID.matcher(normalizedLink);
        if (queryMatcher.find()) {
            return parseArticleId(queryMatcher.group(1), link);
        }

        Matcher pathMatcher = PATH_ARTICLE_ID.matcher(normalizedLink);
        long articleId = -1;
        while (pathMatcher.find()) {
            articleId = parseArticleId(pathMatcher.group(1), link);
        }
        if (articleId > 0) {
            return articleId;
        }
        throw new InvalidCafeArticleLinkException(link);
    }

    private static long parseArticleId(String value, String link) {
        try {
            long articleId = Long.parseLong(value);
            if (articleId > 0) {
                return articleId;
            }
        } catch (NumberFormatException ignored) {
            // Converted to a domain-specific error below.
        }
        throw new InvalidCafeArticleLinkException(link);
    }

}
