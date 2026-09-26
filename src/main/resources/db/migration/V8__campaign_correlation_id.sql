-- The X-Correlation-Id of the upload request that created the campaign. Background work
-- (fan-out, sending, completion) has no HTTP request of its own, so it logs this id:
-- one search for it in the logs shows the campaign's whole journey.
ALTER TABLE campaign ADD COLUMN correlation_id varchar(64) NULL;
