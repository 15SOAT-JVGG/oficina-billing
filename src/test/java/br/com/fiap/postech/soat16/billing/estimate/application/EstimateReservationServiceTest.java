package br.com.fiap.postech.soat16.billing.estimate.application;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import br.com.fiap.postech.soat16.billing.estimate.application.command.ProcessReservationResultCommand;
import br.com.fiap.postech.soat16.billing.estimate.application.port.out.EstimateReservationPersistencePort;
import br.com.fiap.postech.soat16.billing.estimate.application.port.out.EventInboxPort;
import br.com.fiap.postech.soat16.billing.estimate.application.port.out.EventOutboxPort;

import io.smallrye.mutiny.Uni;

@ExtendWith(MockitoExtension.class)
@DisplayName("EstimateReservationService — resposta de reserva")
class EstimateReservationServiceTest {
    @Mock EventInboxPort inbox;
    @Mock EstimateReservationPersistencePort estimates;
    @Mock EventOutboxPort outbox;
    private EstimateReservationService service;
    private final UUID eventId = UUID.randomUUID();
    private final UUID estimateId = UUID.randomUUID();
    private final UUID workOrderId = UUID.randomUUID();
    private final UUID sagaId = UUID.randomUUID();
    private final UUID correlationId = UUID.randomUUID();

    @BeforeEach void setUp() { service = new EstimateReservationService(inbox, estimates, outbox); }

    @Test @DisplayName("ignora entrega repetida")
    void deduplicates() {
        when(inbox.claim(eventId, workOrderId, "parts.reserved")).thenReturn(Uni.createFrom().item(false));
        service.process(command("parts.reserved")).await().indefinitely();
        verify(estimates, never()).queueDecisionNotification(any(), any(), any(), any(), any(), any(), any(), any());
        verify(outbox, never()).recordCancelled(any(), any(), any(), any(), any(), any(), any(), any());
    }

    @Test @DisplayName("atualiza o estimate após reserva")
    void queuesDurableDecisionNotification() {
        when(inbox.claim(eventId, workOrderId, "parts.reserved")).thenReturn(Uni.createFrom().item(true));
        when(estimates.queueDecisionNotification(eq(estimateId), eq(workOrderId), eq(eventId), any(), any(), any(),
                any(), eq("tp"))).thenReturn(Uni.createFrom().item(1));
        service.process(command("parts.reserved")).await().indefinitely();
        verify(estimates).queueDecisionNotification(eq(estimateId), eq(workOrderId), eq(eventId), any(), any(), any(),
                any(), eq("tp"));
        verify(outbox, never()).recordCancelled(any(), any(), any(), any(), any(), any(), any(), any());
    }

    @Test @DisplayName("cancela e publica causa da falha de reserva")
    void cancelsOnFailure() {
        when(inbox.claim(eventId, workOrderId, "parts.reservation-failed")).thenReturn(Uni.createFrom().item(true));
        when(estimates.cancel(estimateId, workOrderId)).thenReturn(Uni.createFrom().item(1));
        when(outbox.recordCancelled(eq(estimateId), eq(workOrderId), eq(sagaId), eq(correlationId), eq(eventId),
                eq("OUT_OF_STOCK"), eq("No stock"), eq("tp"))).thenReturn(Uni.createFrom().voidItem());
        service.process(command("parts.reservation-failed")).await().indefinitely();
        verify(outbox).recordCancelled(estimateId, workOrderId, sagaId, correlationId, eventId,
                "OUT_OF_STOCK", "No stock", "tp");
    }

    @Test @DisplayName("falha para recusa sem estimate pendente")
    void rejectsMissingEstimate() {
        when(inbox.claim(eventId, workOrderId, "parts.reservation-failed")).thenReturn(Uni.createFrom().item(true));
        when(estimates.cancel(estimateId, workOrderId)).thenReturn(Uni.createFrom().item(0));
        assertThrows(IllegalStateException.class,
                () -> service.process(command("parts.reservation-failed")).await().indefinitely());
        verify(outbox, never()).recordCancelled(any(), any(), any(), any(), any(), any(), any(), any());
    }

    private ProcessReservationResultCommand command(String type) {
        return new ProcessReservationResultCommand(eventId, type, estimateId, estimateId, workOrderId, sagaId,
                correlationId, "OUT_OF_STOCK", "No stock", "tp");
    }
}
