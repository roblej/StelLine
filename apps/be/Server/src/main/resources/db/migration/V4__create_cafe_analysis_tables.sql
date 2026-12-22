CREATE TABLE cafe_analysis_job (
    payload_hash VARCHAR(64) PRIMARY KEY,
    article_title VARCHAR(1000) NOT NULL,
    next_attempt_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    result_json TEXT,
    delivered_at TIMESTAMP WITH TIME ZONE
);

CREATE INDEX cafe_analysis_job_pending_idx ON cafe_analysis_job (next_attempt_at);

CREATE TABLE cafe_analysis_result (
    payload_hash VARCHAR(64) PRIMARY KEY,
    result_json TEXT NOT NULL,
    received_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);
