package br.com.fiap.postech.soat16.billing.estimate.adapter.out.persistence;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.smallrye.mutiny.Uni;

@DisplayName("EstimateRepository — transição para estado de reserva")
class EstimateRepositoryTest {
    @Test
    @DisplayName("limita cancelamento a estimate pendente da OS correspondente")
    void cancelsOnlyPendingEstimateForWorkOrder() {
        var repository = new CapturingRepository();
        UUID estimateId = UUID.randomUUID();
        UUID workOrderId = UUID.randomUUID();

        assertEquals(1, repository.cancel(estimateId, workOrderId).await().indefinitely());
        assertEquals("status = 'CANCELLED' where id = ?1 and workOrderId = ?2 and status = 'PENDING_RESERVATION'",
                repository.query);
        assertEquals(estimateId, repository.parameters[0]);
        assertEquals(workOrderId, repository.parameters[1]);
    }

    @Test
    @DisplayName("marca estimate pendente aguardando aprovação após reserva")
    void marksWaitingApprovalOnlyForPendingEstimate() {
        var repository = new CapturingRepository();
        UUID estimateId = UUID.randomUUID();
        UUID workOrderId = UUID.randomUUID();

        assertEquals(1, repository.markWaitingApproval(estimateId, workOrderId).await().indefinitely());
        assertEquals("status = 'WAITING_APPROVAL' where id = ?1 and workOrderId = ?2 and status = 'PENDING_RESERVATION'",
                repository.query);
        assertEquals(estimateId, repository.parameters[0]);
        assertEquals(workOrderId, repository.parameters[1]);
    }

    private static class CapturingRepository extends EstimateRepository {
        private String query;
        private Object[] parameters;

        @Override
        public Uni<Integer> update(String update, Object... params) {
            query = update;
            parameters = params;
            return Uni.createFrom().item(1);
        }
    }
}
