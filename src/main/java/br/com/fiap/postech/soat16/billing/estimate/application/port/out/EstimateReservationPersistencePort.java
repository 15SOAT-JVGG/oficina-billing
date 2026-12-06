package br.com.fiap.postech.soat16.billing.estimate.application.port.out;

import java.time.OffsetDateTime;
import java.util.UUID;

import io.smallrye.mutiny.Uni;

public interface EstimateReservationPersistencePort {
    Uni<Integer> cancel(UUID estimateId, UUID workOrderId);
    Uni<Integer> markWaitingApproval(UUID estimateId, UUID workOrderId);
    Uni<Integer> queueDecisionNotification(UUID estimateId, UUID workOrderId, UUID reservationEventId,
            UUID approveTokenId, UUID rejectTokenId, OffsetDateTime issuedAt, OffsetDateTime expiresAt,
            String traceparent);
}
