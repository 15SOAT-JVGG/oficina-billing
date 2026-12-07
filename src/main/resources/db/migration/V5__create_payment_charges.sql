CREATE TABLE payment_charge (
    charge_id uuid PRIMARY KEY,
    estimate_id uuid NOT NULL UNIQUE REFERENCES estimate(estimate_id),
    work_order_id uuid NOT NULL UNIQUE,
    customer_id uuid NOT NULL,
    customer_email varchar(254) NOT NULL,
    saga_id uuid NOT NULL,
    correlation_id uuid NOT NULL,
    execution_event_id uuid NOT NULL,
    charge_issued_event_id uuid NOT NULL UNIQUE,
    idempotency_key varchar(100) NOT NULL UNIQUE,
    amount numeric(12,2) NOT NULL CHECK (amount > 0),
    currency varchar(3) NOT NULL CHECK (currency = 'BRL'),
    status varchar(12) NOT NULL CHECK (status IN ('PENDING', 'PAID', 'DECLINED')),
    created_at timestamptz NOT NULL,
    confirmed_at timestamptz,
    gateway_attempts integer NOT NULL DEFAULT 0,
    gateway_lease_until timestamptz,
    traceparent varchar(255)
);

CREATE INDEX ix_payment_charge_pending_gateway ON payment_charge(gateway_lease_until, created_at)
    WHERE status = 'PENDING';

CREATE TABLE billing_charge_email_outbox (
    charge_id uuid PRIMARY KEY REFERENCES payment_charge(charge_id) ON DELETE CASCADE,
    status varchar(12) NOT NULL DEFAULT 'PENDING' CHECK (status IN ('PENDING', 'PROCESSING', 'SENT')),
    attempts integer NOT NULL DEFAULT 0,
    next_attempt_at timestamptz NOT NULL DEFAULT now(),
    lease_until timestamptz,
    sent_at timestamptz,
    last_error varchar(500),
    created_at timestamptz NOT NULL DEFAULT now()
);
