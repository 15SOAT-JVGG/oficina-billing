package br.com.fiap.postech.soat16.billing.payment.domain.model;

/** Situação da order no gateway, já reduzida ao que a cobrança precisa decidir. */
public enum PaymentOrderStatus {
    OPEN,
    PAID,
    DECLINED,
    EXPIRED
}
