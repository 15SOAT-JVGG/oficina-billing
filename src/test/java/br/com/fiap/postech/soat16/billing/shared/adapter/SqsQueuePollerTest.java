package br.com.fiap.postech.soat16.billing.shared.adapter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.opentelemetry.api.OpenTelemetry;
import io.smallrye.mutiny.Uni;
import io.vertx.core.Vertx;
import software.amazon.awssdk.services.sqs.SqsAsyncClient;
import software.amazon.awssdk.services.sqs.model.ChangeMessageVisibilityRequest;
import software.amazon.awssdk.services.sqs.model.ChangeMessageVisibilityResponse;
import software.amazon.awssdk.services.sqs.model.DeleteMessageRequest;
import software.amazon.awssdk.services.sqs.model.DeleteMessageResponse;
import software.amazon.awssdk.services.sqs.model.Message;
import software.amazon.awssdk.services.sqs.model.MessageAttributeValue;
import software.amazon.awssdk.services.sqs.model.MessageSystemAttributeName;
import software.amazon.awssdk.services.sqs.model.ReceiveMessageRequest;
import software.amazon.awssdk.services.sqs.model.ReceiveMessageResponse;

@DisplayName("SqsQueuePoller — confirmação após processamento")
class SqsQueuePollerTest {
    @Test
    @DisplayName("ignora filas não configuradas sem criar cliente SQS")
    void skipsUnconfiguredQueue() {
        var poller = new SqsQueuePoller(new EventTracing(OpenTelemetry.noop()));
        await(() -> poller.pollConfigured(Optional.empty(), (body, traceparent) -> {
            throw new AssertionError("Handler não deveria receber mensagem");
        }));
        await(() -> poller.scheduledPoll(Optional.of(" "), (body, traceparent) -> {
            throw new AssertionError("Handler não deveria receber mensagem");
        }, "SQS test failure"));
    }

    @Test
    @DisplayName("scheduled polling logs and recovers transport failures")
    void recoversScheduledPollFailure() {
        var poller = new SqsQueuePoller(new EventTracing(OpenTelemetry.noop()));
        var client = mock(SqsAsyncClient.class);
        poller.client = client;
        when(client.receiveMessage(any(ReceiveMessageRequest.class)))
                .thenReturn(CompletableFuture.failedFuture(new IllegalStateException("offline")));

        await(() -> poller.scheduledPoll(Optional.of("queue"), (body, traceparent) -> Uni.createFrom().voidItem(),
                "SQS test failure"));

        verify(client, never()).deleteMessage(any(DeleteMessageRequest.class));
    }

    @Test
    @DisplayName("apaga a mensagem após handler bem sucedido e propaga traceparent")
    void deletesOnlyAfterSuccessfulHandler() {
        var poller = pollerWith(message("payload", "trace"));
        var receivedTrace = new AtomicReference<String>();
        await(() -> poller.poll("queue", (body, traceparent) -> {
            assertEquals("payload", body);
            receivedTrace.set(traceparent);
            return Uni.createFrom().voidItem();
        }));

        assertEquals("trace", receivedTrace.get());
        verify(poller.client).deleteMessage(any(DeleteMessageRequest.class));
    }

    @Test
    @DisplayName("mantém a mensagem na fila se o handler falhar")
    void doesNotDeleteWhenHandlerFails() {
        var poller = pollerWith(message("payload", null, "3"));
        when(poller.client.changeMessageVisibility(any(ChangeMessageVisibilityRequest.class))).thenReturn(
                CompletableFuture.completedFuture(ChangeMessageVisibilityResponse.builder().build()));

        assertThrows(RuntimeException.class, () -> await(() -> poller.poll("queue",
                (body, traceparent) -> Uni.createFrom().failure(new IllegalStateException("retry")))));

        verify(poller.client, never()).deleteMessage(any(DeleteMessageRequest.class));
        var retry = org.mockito.ArgumentCaptor.forClass(ChangeMessageVisibilityRequest.class);
        verify(poller.client).changeMessageVisibility(retry.capture());
        assertEquals(8, retry.getValue().visibilityTimeout());
    }

    @Test
    @DisplayName("não executa handler nem delete quando a fila está vazia")
    void skipsEmptyQueue() {
        var poller = new SqsQueuePoller(new EventTracing(OpenTelemetry.noop()));
        var client = mock(SqsAsyncClient.class);
        poller.client = client;
        when(client.receiveMessage(any(ReceiveMessageRequest.class))).thenReturn(CompletableFuture.completedFuture(
                ReceiveMessageResponse.builder().build()));

        await(() -> poller.poll("queue", (body, traceparent) -> {
            throw new AssertionError("Handler não deveria receber mensagem");
        }));

        verify(client, never()).deleteMessage(any(DeleteMessageRequest.class));
    }

    private SqsQueuePoller pollerWith(Message message) {
        var poller = new SqsQueuePoller(new EventTracing(OpenTelemetry.noop()));
        var client = mock(SqsAsyncClient.class);
        poller.client = client;
        when(client.receiveMessage(any(ReceiveMessageRequest.class))).thenReturn(CompletableFuture.completedFuture(
                ReceiveMessageResponse.builder().messages(message).build()));
        when(client.deleteMessage(any(DeleteMessageRequest.class))).thenReturn(
                CompletableFuture.completedFuture(DeleteMessageResponse.builder().build()));
        return poller;
    }

    private Message message(String body, String traceparent) {
        return message(body, traceparent, null);
    }

    private Message message(String body, String traceparent, String receiveCount) {
        var builder = Message.builder().body(body).receiptHandle("receipt");
        if (traceparent != null) {
            builder.messageAttributes(java.util.Map.of("traceparent", MessageAttributeValue.builder()
                    .dataType("String").stringValue(traceparent).build()));
        }
        if (receiveCount != null) {
            builder.attributes(java.util.Map.of(MessageSystemAttributeName.APPROXIMATE_RECEIVE_COUNT, receiveCount));
        }
        return builder.build();
    }

    private <T> T await(Supplier<Uni<T>> action) {
        var vertx = Vertx.vertx();
        var completed = new CountDownLatch(1);
        var result = new AtomicReference<T>();
        var failure = new AtomicReference<Throwable>();
        vertx.runOnContext(ignored -> {
            try {
                action.get().subscribe().with(value -> {
                    result.set(value);
                    completed.countDown();
                }, error -> {
                    failure.set(error);
                    completed.countDown();
                });
            } catch (Throwable exception) {
                failure.set(exception);
                completed.countDown();
            }
        });
        try {
            if (!completed.await(5, TimeUnit.SECONDS)) {
                throw new IllegalStateException("Timed out waiting for SQS poller");
            }
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted waiting for SQS poller", exception);
        } finally {
            vertx.close().toCompletionStage().toCompletableFuture().join();
        }
        if (failure.get() != null) {
            throw new RuntimeException(failure.get());
        }
        return result.get();
    }
}
