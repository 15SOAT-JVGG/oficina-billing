-- Estado do orçamento e envelope de eventos de catálogo sem OS correlata.
ALTER TABLE estimate ADD COLUMN status varchar(24) NOT NULL DEFAULT 'PENDING_RESERVATION';
ALTER TABLE estimate ADD CONSTRAINT ck_estimate_status
    CHECK (status IN ('PENDING_RESERVATION', 'WAITING_APPROVAL', 'CANCELLED'));
ALTER TABLE billing_event_inbox ALTER COLUMN work_order_id DROP NOT NULL;
ALTER TABLE billing_event_outbox ALTER COLUMN work_order_id DROP NOT NULL;
ALTER TABLE billing_event_outbox ADD COLUMN message_group_id varchar(36);
