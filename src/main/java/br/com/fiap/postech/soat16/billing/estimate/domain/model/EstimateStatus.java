package br.com.fiap.postech.soat16.billing.estimate.domain.model;

public enum EstimateStatus {
    PENDING_RESERVATION,
    PENDING_NOTIFICATION,
    WAITING_APPROVAL,
    APPROVED,
    REJECTED,
    CANCELLED,
    EXPIRED
}
