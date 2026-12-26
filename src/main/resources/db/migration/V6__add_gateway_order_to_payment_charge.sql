-- Order do Mercado Pago que cobra esta payment_charge. Nula até a criação ser confirmada pela API e
-- outra vez nula quando a order expira sem pagamento e uma nova precisa ser emitida.
ALTER TABLE payment_charge
    ADD COLUMN gateway_order_id varchar(64),
    ADD COLUMN qr_data varchar(2000),
    ADD CONSTRAINT uk_payment_charge_gateway_order UNIQUE (gateway_order_id),
    ADD CONSTRAINT ck_payment_charge_gateway_order_qr CHECK ((gateway_order_id IS NULL) = (qr_data IS NULL));
