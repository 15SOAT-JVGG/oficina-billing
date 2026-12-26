package br.com.fiap.postech.soat16.billing.payment.application.command;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;

public record PendingChargeCommand(UUID id, UUID estimateId, UUID workOrderId, UUID customerId,
        String customerEmail, UUID sagaId, UUID correlationId, BigDecimal amount, String currency,
        OffsetDateTime createdAt, UUID executionEventId, UUID chargeIssuedEventId, String idempotencyKey,
        String traceparent, String gatewayOrderId) {
}
