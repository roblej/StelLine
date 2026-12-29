CREATE TABLE visitor_daily_summary (
    visit_date DATE PRIMARY KEY,
    views BIGINT NOT NULL DEFAULT 0,
    unique_visitors BIGINT NOT NULL DEFAULT 0,
    bot_views BIGINT NOT NULL DEFAULT 0,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);

INSERT INTO visitor_daily_summary (visit_date, views, unique_visitors, bot_views, updated_at)
SELECT
    v.visit_date,
    SUM(CASE WHEN v.bot = FALSE THEN 1 ELSE 0 END),
    COUNT(DISTINCT CASE WHEN v.bot = FALSE THEN v.visitor_hash END),
    SUM(CASE WHEN v.bot = TRUE THEN 1 ELSE 0 END),
    CURRENT_TIMESTAMP
FROM visitor_log v
GROUP BY v.visit_date;
