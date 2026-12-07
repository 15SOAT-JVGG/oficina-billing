package br.com.fiap.postech.soat16.billing.payment.application.command;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;

public record ExecutionCompletedCommand(UUID eventId, UUID workOrderId, UUID estimateId, UUID sagaId,
        UUID correlationId, UUID causationId, OffsetDateTime occurredAt, BigDecimal finalAmount,
        String traceparent) {
}
