ALTER TABLE notice ADD COLUMN timeline_reviewed_at TIMESTAMP WITH TIME ZONE;

UPDATE notice
SET timeline_reviewed_at = CURRENT_TIMESTAMP
WHERE id IN (
    SELECT notice_id FROM timeline_event WHERE status <> 'DRAFT' OR version > 0
);
