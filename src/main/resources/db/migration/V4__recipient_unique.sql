-- A recipientId may appear only once per campaign. Duplicate CSV rows are dropped by
-- INSERT ... ON CONFLICT DO NOTHING, which works while streaming (no in-memory "seen" set).
CREATE UNIQUE INDEX uq_recipient_campaign_ref ON recipient (campaign_id, recipient_ref);

-- The unique index above starts with campaign_id, so it already serves lookups by campaign.
DROP INDEX idx_recipient_campaign;

-- Credit check counts a tenant's campaigns.
CREATE INDEX idx_campaign_tenant_created ON campaign (tenant_id, created_at DESC);
