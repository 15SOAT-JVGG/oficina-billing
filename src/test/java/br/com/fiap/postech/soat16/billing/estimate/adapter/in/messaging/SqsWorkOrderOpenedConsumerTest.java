package br.com.fiap.postech.soat16.billing.estimate.adapter.in.messaging;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import br.com.fiap.postech.soat16.billing.estimate.application.EstimateCreationService;
import br.com.fiap.postech.soat16.billing.estimate.application.EstimateReservationService;
import br.com.fiap.postech.soat16.billing.estimate.application.WorkOrderOpenedOutcome;
import br.com.fiap.postech.soat16.billing.estimate.application.command.ProcessReservationResultCommand;
import br.com.fiap.postech.soat16.billing.estimate.application.command.ProcessWorkOrderOpenedCommand;
import br.com.fiap.postech.soat16.billing.estimate.application.result.WorkOrderOpenedResult;

import io.smallrye.mutiny.Uni;
import io.vertx.core.Vertx;
import software.amazon.awssdk.services.sqs.SqsAsyncClient;
import software.amazon.awssdk.services.sqs.model.DeleteMessageResponse;
import software.amazon.awssdk.services.sqs.model.Message;
import software.amazon.awssdk.services.sqs.model.MessageAttributeValue;
import software.amazon.awssdk.services.sqs.model.ReceiveMessageRequest;
import software.amazon.awssdk.services.sqs.model.ReceiveMessageResponse;

@DisplayName("SqsWorkOrderOpenedConsumer — roteamento de evento")
class SqsWorkOrderOpenedConsumerTest {
    private final WorkOrderOpenedDecoder openedDecoder = mock(WorkOrderOpenedDecoder.class);
    private final EstimateCreationService creation = mock(EstimateCreationService.class);
    private final ReservationResultDecoder reservationDecoder = mock(ReservationResultDecoder.class);
    private final EstimateReservationService reservationService = mock(EstimateReservationService.class);
    private final SqsWorkOrderOpenedConsumer consumer = new SqsWorkOrderOpenedConsumer(
            openedDecoder, creation, reservationDecoder, reservationService);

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

    @Test
    @DisplayName("consome a mensagem da fila e apaga somente após processar")
    void pollsAndDeletesProcessedMessage() throws Exception {
        String body = "{\"type\":\"parts.reserved\"}";
        String traceparent = "00-trace";
        var command = reservationCommand();
        when(reservationDecoder.decode(body, traceparent)).thenReturn(command);
        when(reservationService.process(command)).thenReturn(Uni.createFrom().voidItem());

        var client = mock(SqsAsyncClient.class);
        consumer.client = client;
        consumer.queueUrl = Optional.of("http://sqs/queue.fifo");
        var message = Message.builder().body(body).receiptHandle("receipt-1")
                .messageAttributes(java.util.Map.of("traceparent", MessageAttributeValue.builder()
                        .dataType("String").stringValue(traceparent).build()))
                .build();
        when(client.receiveMessage(org.mockito.ArgumentMatchers.any(ReceiveMessageRequest.class)))
                .thenReturn(CompletableFuture.completedFuture(ReceiveMessageResponse.builder().messages(message).build()));
        when(client.deleteMessage(org.mockito.ArgumentMatchers.any(software.amazon.awssdk.services.sqs.model.DeleteMessageRequest.class)))
                .thenReturn(CompletableFuture.completedFuture(DeleteMessageResponse.builder().build()));

        awaitOnVertx(consumer::pollOnce);

        verify(reservationService).process(command);
        var request = org.mockito.ArgumentCaptor.forClass(software.amazon.awssdk.services.sqs.model.DeleteMessageRequest.class);
        verify(client).deleteMessage(request.capture());
        assertEquals("http://sqs/queue.fifo", request.getValue().queueUrl());
        assertEquals("receipt-1", request.getValue().receiptHandle());
    }

    @Test
    @DisplayName("mantém mensagem na fila se o processamento falhar")
    void doesNotDeleteMessageWhenProcessingFails() throws Exception {
        String body = "{\"type\":\"parts.reserved\"}";
        var command = reservationCommand();
        when(reservationDecoder.decode(body, null)).thenReturn(command);
        when(reservationService.process(command)).thenReturn(Uni.createFrom().failure(new IllegalStateException("retry")));
        var client = mock(SqsAsyncClient.class);
        consumer.client = client;
        consumer.queueUrl = Optional.of("queue");
        when(client.receiveMessage(org.mockito.ArgumentMatchers.any(ReceiveMessageRequest.class)))
                .thenReturn(CompletableFuture.completedFuture(ReceiveMessageResponse.builder()
                        .messages(Message.builder().body(body).receiptHandle("receipt-2").build()).build()));

        org.junit.jupiter.api.Assertions.assertThrows(RuntimeException.class,
                () -> awaitOnVertx(consumer::pollOnce));

        verify(client, org.mockito.Mockito.never())
                .deleteMessage(org.mockito.ArgumentMatchers.any(software.amazon.awssdk.services.sqs.model.DeleteMessageRequest.class));
    }

    private void awaitOnVertx(Supplier<Uni<Void>> operation) throws Exception {
        var vertx = Vertx.vertx();
        var completed = new CountDownLatch(1);
        var failure = new AtomicReference<Throwable>();
        vertx.runOnContext(ignored -> operation.get().subscribe().with(ignoredValue -> completed.countDown(), error -> {
            failure.set(error);
            completed.countDown();
        }));
        try {
            org.junit.jupiter.api.Assertions.assertTrue(completed.await(5, TimeUnit.SECONDS));
        } finally {
            vertx.close().toCompletionStage().toCompletableFuture().get(5, TimeUnit.SECONDS);
        }
        if (failure.get() != null) {
            throw new RuntimeException(failure.get());
        }
    }

    private ProcessReservationResultCommand reservationCommand() {
        UUID id = UUID.randomUUID();
        return new ProcessReservationResultCommand(id, "parts.reserved", id, id, id, id, id,
                null, null, "00-trace");
    }
}
