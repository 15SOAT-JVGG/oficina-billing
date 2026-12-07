package br.com.fiap.postech.soat16.billing.estimate.adapter.in.messaging;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import br.com.fiap.postech.soat16.billing.estimate.application.EstimateCreationService;
import br.com.fiap.postech.soat16.billing.estimate.application.EstimateReservationService;
import br.com.fiap.postech.soat16.billing.estimate.application.WorkOrderOpenedOutcome;
import br.com.fiap.postech.soat16.billing.estimate.application.command.ProcessReservationResultCommand;
import br.com.fiap.postech.soat16.billing.estimate.application.command.ProcessWorkOrderOpenedCommand;
import br.com.fiap.postech.soat16.billing.estimate.application.result.WorkOrderOpenedResult;
import br.com.fiap.postech.soat16.billing.shared.adapter.SqsQueuePoller;

import io.smallrye.mutiny.Uni;

@DisplayName("SqsWorkOrderOpenedConsumer — roteamento de evento")
class SqsWorkOrderOpenedConsumerTest {
    private final WorkOrderOpenedDecoder openedDecoder = mock(WorkOrderOpenedDecoder.class);
    private final EstimateCreationService creation = mock(EstimateCreationService.class);
    private final ReservationResultDecoder reservationDecoder = mock(ReservationResultDecoder.class);
    private final EstimateReservationService reservationService = mock(EstimateReservationService.class);
    private final SqsQueuePoller poller = mock(SqsQueuePoller.class);
    private final SqsWorkOrderOpenedConsumer consumer = new SqsWorkOrderOpenedConsumer(
            openedDecoder, creation, reservationDecoder, reservationService, poller);

    @Test
    @DisplayName("roteia parts.reserved para o fluxo de reserva e mantém traceparent")
    void routesReservedEvent() {
        String body = "{\"type\":\"parts.reserved\"}";
        String traceparent = "00-trace";
        var command = reservationCommand();
        when(reservationDecoder.decode(body, traceparent)).thenReturn(command);
        when(reservationService.process(command)).thenReturn(Uni.createFrom().voidItem());

        consumer.processEvent(body, traceparent).await().indefinitely();

        verify(reservationService).process(command);
    }

    @Test
    @DisplayName("roteia eventos de abertura para criação de estimate")
    void routesWorkOrderOpenedEvent() {
        String body = "{\"type\":\"work-order.opened\"}";
        String traceparent = "00-trace";
        ProcessWorkOrderOpenedCommand command = mock(ProcessWorkOrderOpenedCommand.class);
        when(openedDecoder.decode(body, traceparent)).thenReturn(command);
        when(creation.process(command)).thenReturn(Uni.createFrom().item(new WorkOrderOpenedResult(WorkOrderOpenedOutcome.CREATED)));

        assertEquals(WorkOrderOpenedOutcome.CREATED,
                ((WorkOrderOpenedResult) consumer.processEvent(body, traceparent).await().indefinitely()).outcome());
        verify(creation).process(command);
    }


    @Test
    @DisplayName("deixa mensagem inválida sem processamento para retentativa")
    void rejectsInvalidJson() {
        assertThrows(RuntimeException.class, () -> consumer.processEvent("not-json", null).await().indefinitely());
        verify(creation, org.mockito.Mockito.never()).process(any());
        verify(reservationService, org.mockito.Mockito.never()).process(any());
    }

    @Test
    @DisplayName("não consulta SQS quando a fila não está configurada")
    void skipsPollWhenQueueIsMissing() {
        consumer.queueUrl = Optional.empty();
        assertEquals(null, consumer.pollOnce().await().indefinitely());
    }

    private ProcessReservationResultCommand reservationCommand() {
        UUID id = UUID.randomUUID();
        return new ProcessReservationResultCommand(id, "parts.reserved", id, id, id, id, id,
                null, null, "00-trace");
    }
}
