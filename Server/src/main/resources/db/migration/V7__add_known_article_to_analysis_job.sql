ALTER TABLE cafe_analysis_job ADD COLUMN source_article_id BIGINT;
ALTER TABLE cafe_analysis_job ADD CONSTRAINT ck_analysis_known_article
    CHECK (source_article_id IS NULL OR (source_article_id > 0 AND source_cafe_id IS NOT NULL));
