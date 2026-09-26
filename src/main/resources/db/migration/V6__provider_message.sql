-- The simulated providers' "outbox to the real world". The PDF says: don't call real
-- SMTP/SMS/push services, log every notification output to the database instead.
-- One row = one message a recipient actually received.
CREATE TABLE provider_message (
    id              uuid         PRIMARY KEY,
    channel         varchar(16)  NOT NULL,
    idempotency_key varchar(255) NOT NULL,
    tenant_id       uuid         NULL,
    notification_id uuid         NULL,
    to_address      varchar(320) NOT NULL,
    body            text         NOT NULL,
    created_at      timestamptz  NOT NULL DEFAULT now(),
    -- Second layer of "no duplicate sends": even if our worker sends the same job twice
    -- (crash + retry), the provider accepts it only once.
    CONSTRAINT uq_provider_message_key UNIQUE (idempotency_key)
);

CREATE INDEX idx_provider_message_channel_created ON provider_message (channel, created_at);
