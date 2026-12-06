package br.com.fiap.postech.soat16.billing.estimate.application.port.out;

import java.util.UUID;

import io.smallrye.mutiny.Uni;

public interface EstimateDecisionPersistencePort {
    Uni<Integer> decideByToken(UUID tokenId, String action);
    Uni<Integer> decide(UUID workOrderId, UUID estimateId, String action, UUID customerId);
}
