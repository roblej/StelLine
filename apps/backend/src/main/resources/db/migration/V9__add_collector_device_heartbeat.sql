CREATE TABLE collector_device_heartbeat (
    device_id VARCHAR(120) PRIMARY KEY,
    app_version VARCHAR(40),
    listener_connected BOOLEAN NOT NULL DEFAULT TRUE,
    received_count BIGINT NOT NULL DEFAULT 0,
    sent_success_count BIGINT NOT NULL DEFAULT 0,
    sent_failed_count BIGINT NOT NULL DEFAULT 0,
    pending_retry_count INTEGER NOT NULL DEFAULT 0,
    last_received_at TIMESTAMP WITH TIME ZONE,
    last_sent_at TIMESTAMP WITH TIME ZONE,
    last_heartbeat_at TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);
