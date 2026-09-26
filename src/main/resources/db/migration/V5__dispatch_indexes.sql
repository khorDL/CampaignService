-- The due-campaign poller looks for SCHEDULED campaigns whose time has come.
-- Partial index: only SCHEDULED rows are indexed, so it stays tiny as campaigns finish.
CREATE INDEX idx_campaign_due ON campaign (schedule_time) WHERE status = 'SCHEDULED';

-- Fan-out joins recipients against the suppression list by (tenant, recipient, channel);
-- uq_suppression (tenant_id, recipient_ref, channel) from V1 already covers that lookup.
