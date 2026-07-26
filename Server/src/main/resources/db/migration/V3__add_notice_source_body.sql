ALTER TABLE notice
    ADD COLUMN source_body TEXT;

ALTER TABLE notice
    ADD COLUMN source_body_fetched_at TIMESTAMP WITH TIME ZONE;

CREATE INDEX idx_notice_source_completeness
    ON notice (source_completeness, source_body_fetched_at);
