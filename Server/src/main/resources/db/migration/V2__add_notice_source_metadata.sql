ALTER TABLE notice
    ADD COLUMN source_published_at TIMESTAMP WITH TIME ZONE;

ALTER TABLE notice
    ADD COLUMN author_name VARCHAR(100);
