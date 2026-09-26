-- The worker's claim query: status = 'PENDING' AND channel = ? AND next_attempt_at <= now
-- ORDER BY next_attempt_at. This partial index matches it exactly and only contains
-- PENDING rows, so it stays small no matter how many jobs have been SENT.
CREATE INDEX idx_job_claim ON notification_job (channel, next_attempt_at) WHERE status = 'PENDING';

-- Superseded by idx_job_claim.
DROP INDEX idx_job_pending;
