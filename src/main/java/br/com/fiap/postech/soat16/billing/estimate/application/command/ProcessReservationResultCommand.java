package br.com.fiap.postech.soat16.billing.estimate.application.command;
import java.util.UUID;
public record ProcessReservationResultCommand(UUID eventId, String eventType, UUID estimateId, UUID reservationId,
        UUID workOrderId, UUID sagaId, UUID correlationId, String code, String message, String traceparent) { }
