package br.com.fiap.postech.soat16.billing.estimate.application;

import java.util.UUID;

import jakarta.enterprise.context.ApplicationScoped;

import br.com.fiap.postech.soat16.billing.estimate.application.port.out.DecisionTokenPort;

import io.smallrye.mutiny.Uni;
import lombok.RequiredArgsConstructor;

@ApplicationScoped
@RequiredArgsConstructor
public class EstimateDecisionService {
    private final DecisionTokenPort signer;
    private final br.com.fiap.postech.soat16.billing.estimate.application.port.out.EstimateDecisionPersistencePort persistence;

    public Uni<Integer> decideByToken(String token) {
        if (token == null || !signer.verify(token)) {
            return Uni.createFrom().item(400);
        }
        return persistence.decideByToken(signer.tokenId(token), signer.action(token));
    }

    public Uni<Integer> decide(UUID workOrderId, UUID estimateId, String action, UUID customerId) {
        if (!validAction(action)) {
            return Uni.createFrom().item(400);
        }
        return persistence.decide(workOrderId, estimateId, action, customerId);
    }

    private static boolean validAction(String action) {
        return "approve".equalsIgnoreCase(action) || "reject".equalsIgnoreCase(action)
                || "APPROVE".equals(action) || "REJECT".equals(action);
    }
}
