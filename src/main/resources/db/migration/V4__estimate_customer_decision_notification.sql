ALTER TABLE estimate ADD COLUMN customer_id uuid;
ALTER TABLE estimate ADD COLUMN customer_email varchar(254);
ALTER TABLE estimate ADD COLUMN reservation_event_id uuid;
ALTER TABLE estimate ADD COLUMN sent_event_id uuid;
ALTER TABLE estimate ADD COLUMN decision_expires_at timestamptz;
ALTER TABLE estimate ADD COLUMN decided_at timestamptz;
ALTER TABLE estimate ADD COLUMN decision varchar(10);
ALTER TABLE estimate DROP CONSTRAINT ck_estimate_status;
ALTER TABLE estimate ALTER COLUMN status TYPE varchar(24);
ALTER TABLE estimate ADD CONSTRAINT ck_estimate_status CHECK (status IN
    ('PENDING_RESERVATION', 'PENDING_NOTIFICATION', 'WAITING_APPROVAL', 'APPROVED', 'REJECTED', 'CANCELLED', 'EXPIRED'));
ALTER TABLE estimate ADD CONSTRAINT ck_estimate_decision CHECK (decision IS NULL OR decision IN ('APPROVED', 'REJECTED'));

CREATE TABLE estimate_decision_token (
    token_id uuid PRIMARY KEY,
    estimate_id uuid NOT NULL REFERENCES estimate(estimate_id) ON DELETE CASCADE,
    action varchar(10) NOT NULL CHECK (action IN ('APPROVE', 'REJECT')),
    issued_at timestamptz NOT NULL,
    expires_at timestamptz NOT NULL,
    consumed_at timestamptz,
    CONSTRAINT uk_estimate_decision_token_action UNIQUE (estimate_id, action),
    CONSTRAINT ck_estimate_decision_token_expiry CHECK (expires_at > issued_at)
);

CREATE TABLE billing_email_outbox (
    estimate_id uuid PRIMARY KEY REFERENCES estimate(estimate_id) ON DELETE CASCADE,
    status varchar(12) NOT NULL DEFAULT 'PENDING' CHECK (status IN ('PENDING', 'PROCESSING', 'SENT')),
    attempts integer NOT NULL DEFAULT 0,
    next_attempt_at timestamptz NOT NULL DEFAULT now(),
    lease_until timestamptz,
    sent_at timestamptz,
    last_error varchar(500),
    traceparent varchar(255),
    created_at timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX ix_billing_email_outbox_pending ON billing_email_outbox(next_attempt_at)
    WHERE status <> 'SENT';
