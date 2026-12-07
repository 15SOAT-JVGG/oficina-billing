package br.com.fiap.postech.soat16.billing.payment.adapter.in.messaging;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.Optional;

import org.junit.jupiter.api.Test;

import br.com.fiap.postech.soat16.billing.payment.application.PaymentService;
import br.com.fiap.postech.soat16.billing.payment.application.command.ExecutionCompletedCommand;
import br.com.fiap.postech.soat16.billing.shared.adapter.SqsQueuePoller;

import io.smallrye.mutiny.Uni;

class ExecutionCompletedSqsConsumerTest {
    private final ExecutionCompletedDecoder decoder = mock(ExecutionCompletedDecoder.class);
    private final PaymentService payments = mock(PaymentService.class);
    private final SqsQueuePoller poller = mock(SqsQueuePoller.class);
    private final ExecutionCompletedSqsConsumer consumer = new ExecutionCompletedSqsConsumer(decoder, payments, poller);

    @Test
    void routesExecutionCompletedEvent() {
        String body = "{\"type\":\"execution.completed\"}";
        String traceparent = "00-trace";
        var command = mock(ExecutionCompletedCommand.class);
        when(decoder.decode(body, traceparent)).thenReturn(command);
        when(payments.processExecutionCompleted(command)).thenReturn(Uni.createFrom().item(true));

        consumer.processEvent(body, traceparent).await().indefinitely();

        verify(payments).processExecutionCompleted(command);
    }

    @Test
    void rejectsUnsupportedAndMalformedEvents() {
        assertThrows(RuntimeException.class,
                () -> consumer.processEvent("{\"type\":\"other\"}", null).await().indefinitely());
        assertThrows(RuntimeException.class,
                () -> consumer.processEvent("not-json", null).await().indefinitely());
    }

    @Test
    void delegatesPollingAndScheduledPolling() {
        consumer.queueUrl = Optional.of("https://sqs.example.test/payments");
        when(poller.pollConfigured(eq(consumer.queueUrl), any())).thenReturn(Uni.createFrom().voidItem());
        when(poller.scheduledPoll(eq(consumer.queueUrl), any(),
                eq("Billing payment SQS consumer failed; message will retry"))).thenReturn(Uni.createFrom().voidItem());

        consumer.pollOnce().await().indefinitely();
        consumer.scheduledPoll().await().indefinitely();

        verify(poller).pollConfigured(eq(consumer.queueUrl), any());
        verify(poller).scheduledPoll(eq(consumer.queueUrl), any(),
                eq("Billing payment SQS consumer failed; message will retry"));
    }
}
