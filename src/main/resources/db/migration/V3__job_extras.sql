-- Columns needed by the delivery worker and the rule engine.

-- Last failure / skip reason, feeds the campaign "error breakdown".
ALTER TABLE notification_job ADD COLUMN last_error varchar(255) NULL;

-- Lease for crash recovery: a PROCESSING job whose lease expired is reclaimed by the reaper.
ALTER TABLE notification_job ADD COLUMN locked_until timestamptz NULL;

-- Hash of tenant + recipient + channel + rendered message, for the 5-minute dedup rule.
ALTER TABLE notification_job ADD COLUMN content_hash varchar(64) NULL;

CREATE INDEX idx_job_dedup ON notification_job (content_hash, updated_at) WHERE status = 'SENT';

-- Reaper scans expired leases.
CREATE INDEX idx_job_processing_lease ON notification_job (locked_until) WHERE status = 'PROCESSING';

-- Recipient's IANA timezone (e.g. Asia/Kuala_Lumpur) for the DND / quiet-hours rule.
-- Nullable: the CSV has no timezone column, so it is derived or defaulted.
ALTER TABLE recipient ADD COLUMN timezone varchar(64) NULL;

-- Why a single delivery attempt failed.
ALTER TABLE delivery_attempt ADD COLUMN error_message varchar(255) NULL;
