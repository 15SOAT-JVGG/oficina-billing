package br.com.fiap.postech.soat16.billing.estimate.application.port.out;

import java.util.UUID;

import io.smallrye.mutiny.Uni;

public interface EstimateReservationPersistencePort {
    Uni<Integer> cancel(UUID estimateId, UUID workOrderId);
    Uni<Integer> markWaitingApproval(UUID estimateId, UUID workOrderId);
}
