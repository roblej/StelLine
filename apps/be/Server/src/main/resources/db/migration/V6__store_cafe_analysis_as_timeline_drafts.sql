ALTER TABLE notice RENAME COLUMN source_article_id TO id;
ALTER TABLE notice ADD COLUMN source_article_id BIGINT;
UPDATE notice SET source_article_id = id;
ALTER TABLE notice ALTER COLUMN source_article_id SET NOT NULL;
CREATE SEQUENCE notice_id_seq START WITH 1000000000000;
ALTER TABLE notice ALTER COLUMN id SET DEFAULT nextval('notice_id_seq');
ALTER TABLE notice ADD COLUMN source_cafe_id BIGINT NOT NULL DEFAULT 29424353;
ALTER TABLE notice ADD COLUMN test_source BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE notice ADD COLUMN timeline_analyzed_at TIMESTAMP WITH TIME ZONE;
ALTER TABLE notice ADD CONSTRAINT uq_notice_cafe_article UNIQUE (source_cafe_id, source_article_id);

ALTER TABLE cafe_analysis_job ADD COLUMN source_cafe_id BIGINT;
ALTER TABLE cafe_analysis_job ADD COLUMN completed_at TIMESTAMP WITH TIME ZONE;
UPDATE cafe_analysis_job SET completed_at = delivered_at WHERE delivered_at IS NOT NULL;
