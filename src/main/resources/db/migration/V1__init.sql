CREATE TABLE tenant (
    id             uuid         PRIMARY KEY,
    name           varchar(255) NOT NULL,
    max_campaigns  int          NOT NULL,
    max_messages   bigint       NOT NULL,
    used_messages  bigint       NOT NULL DEFAULT 0,
    created_at     timestamptz  NOT NULL DEFAULT now()
);

CREATE TABLE campaign (
    id               uuid         PRIMARY KEY,
    tenant_id        uuid         NOT NULL REFERENCES tenant(id),
    name             varchar(255) NOT NULL,
    channel          varchar(16)  NOT NULL,
    template         text         NOT NULL,
    status           varchar(16)  NOT NULL,
    schedule_time    timestamptz  NULL,
    transactional    boolean      NOT NULL DEFAULT false,
    total_recipients int          NOT NULL DEFAULT 0,
    created_at       timestamptz  NOT NULL DEFAULT now()
);

CREATE INDEX idx_campaign_tenant_status ON campaign (tenant_id, status);

CREATE TABLE recipient (
    id            uuid         PRIMARY KEY,
    campaign_id   uuid         NOT NULL REFERENCES campaign(id),
    tenant_id     uuid         NOT NULL,
    recipient_ref varchar(255) NOT NULL,
    email         varchar(320) NULL,
    phone         varchar(32)  NULL
);

CREATE INDEX idx_recipient_campaign ON recipient (campaign_id);

CREATE TABLE notification_job (
    id              uuid         PRIMARY KEY,
    tenant_id       uuid         NOT NULL,
    campaign_id     uuid         NOT NULL REFERENCES campaign(id),
    recipient_id    uuid         NOT NULL REFERENCES recipient(id),
    channel         varchar(16)  NOT NULL,
    status          varchar(16)  NOT NULL,
    retry_count     int          NOT NULL DEFAULT 0,
    next_attempt_at timestamptz  NULL,
    idempotency_key varchar(255) NOT NULL,
    created_at      timestamptz  NOT NULL DEFAULT now(),
    updated_at      timestamptz  NOT NULL DEFAULT now(),
    CONSTRAINT uq_job_idempotency_key UNIQUE (idempotency_key)
);

CREATE INDEX idx_job_tenant_status ON notification_job (tenant_id, status);
CREATE INDEX idx_job_campaign_status ON notification_job (campaign_id, status);
CREATE INDEX idx_job_pending ON notification_job (next_attempt_at) WHERE status = 'PENDING';

CREATE TABLE delivery_attempt (
    id                  uuid         PRIMARY KEY,
    job_id              uuid         NOT NULL REFERENCES notification_job(id),
    tenant_id           uuid         NOT NULL,
    attempt_no          int          NOT NULL,
    provider_message_id varchar(255) NULL,
    provider_status     varchar(32)  NOT NULL,
    latency_ms          int          NULL,
    created_at          timestamptz  NOT NULL DEFAULT now()
);

CREATE INDEX idx_attempt_job ON delivery_attempt (job_id);

CREATE TABLE outbox_event (
    id             uuid        PRIMARY KEY,
    aggregate_type varchar(64) NOT NULL,
    aggregate_id   uuid        NOT NULL,
    type           varchar(64) NOT NULL,
    payload        text        NOT NULL,
    created_at     timestamptz NOT NULL DEFAULT now(),
    published_at   timestamptz NULL
);

CREATE INDEX idx_outbox_unpublished ON outbox_event (created_at) WHERE published_at IS NULL;

CREATE TABLE suppression_entry (
    id            uuid         PRIMARY KEY,
    tenant_id     uuid         NOT NULL,
    recipient_ref varchar(255) NOT NULL,
    channel       varchar(16)  NOT NULL,
    CONSTRAINT uq_suppression UNIQUE (tenant_id, recipient_ref, channel)
);
