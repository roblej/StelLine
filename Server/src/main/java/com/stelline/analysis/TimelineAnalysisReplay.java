package com.stelline.analysis;

import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.jdbc.core.JdbcTemplate;

import com.stelline.ServerApplication;

import tools.jackson.databind.json.JsonMapper;

/** Revalidates completed historical analysis outputs using the current parser. */
public final class TimelineAnalysisReplay {

    private TimelineAnalysisReplay() {
    }

    public static void main(String[] args) {
        if (args.length != 1 || !args[0].matches("[1-9][0-9]*")) {
            throw new IllegalArgumentException("Expected the historic batch cafe ID");
        }
        long cafeId = Long.parseLong(args[0]);
        try (var context = new SpringApplicationBuilder(ServerApplication.class)
                .web(WebApplicationType.NONE)
                .run("--stelline.analysis.worker-enabled=false")) {
            var jdbc = context.getBean(JdbcTemplate.class);
            var persistence = context.getBean(CafeAnalysisPersistence.class);
            var mapper = context.getBean(JsonMapper.class);
            var outputs = jdbc.query("""
                    SELECT j.source_article_id, j.result_json
                    FROM cafe_analysis_job j
                    JOIN notice n ON n.source_cafe_id = j.source_cafe_id
                        AND n.source_article_id = j.source_article_id
                    WHERE j.source_cafe_id = ? AND j.completed_at IS NOT NULL
                      AND j.payload_hash = encode(sha256(convert_to(
                          'stellive-history:' || j.source_cafe_id || ':' || j.source_article_id, 'UTF8')), 'hex')
                      AND j.result_json IS NOT NULL AND n.source_body IS NOT NULL
                    ORDER BY j.notification_posted_at, j.source_article_id
                    """, (row, index) -> new Archived(row.getLong(1), row.getString(2)), cafeId);
            int candidates = 0;
            int recovered = 0;
            for (var entry : outputs) {
                var analysis = mapper.readTree(entry.result()).path("analysis");
                if (!analysis.path("events").isArray()) {
                    continue;
                }
                candidates += analysis.path("events").size();
                recovered += persistence.revalidate(cafeId, entry.articleId(), analysis);
            }
            System.out.printf("TIMELINE_REPLAY notices=%d candidates=%d recovered=%d%n",
                    outputs.size(), candidates, recovered);
        }
    }

    private record Archived(long articleId, String result) {
    }
}
