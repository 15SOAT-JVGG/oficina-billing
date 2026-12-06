package br.com.fiap.postech.soat16.billing.estimate.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.UUID;

import org.junit.jupiter.api.Test;

import br.com.fiap.postech.soat16.billing.estimate.application.port.out.DecisionTokenPort;
import br.com.fiap.postech.soat16.billing.estimate.application.port.out.EstimateDecisionPersistencePort;

import io.smallrye.mutiny.Uni;

class EstimateDecisionServiceTest {
    private final DecisionTokenPort signer = mock(DecisionTokenPort.class);
    private final EstimateDecisionPersistencePort persistence = mock(EstimateDecisionPersistencePort.class);
    private final EstimateDecisionService service = new EstimateDecisionService(signer, persistence);

    @Test
    void forgedAndMalformedTokenAreRejectedBeforePersistence() {
        when(signer.verify("forged")).thenReturn(false);
        assertEquals(400, service.decideByToken("forged").await().indefinitely());
        assertEquals(400, service.decideByToken(null).await().indefinitely());
        verify(persistence, never()).decideByToken(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any());
    }

    @Test
    void rejectsUnsupportedActionAndDelegatesValidCustomerDecisionWithOwner() {
        UUID workOrder = UUID.randomUUID();
        UUID estimate = UUID.randomUUID();
        UUID customer = UUID.randomUUID();
        assertEquals(400, service.decide(workOrder, estimate, "delete", customer).await().indefinitely());
        when(persistence.decide(workOrder, estimate, "approve", customer)).thenReturn(Uni.createFrom().item(204));
        assertEquals(204, service.decide(workOrder, estimate, "approve", customer).await().indefinitely());
        verify(persistence).decide(workOrder, estimate, "approve", customer);
    }
}
