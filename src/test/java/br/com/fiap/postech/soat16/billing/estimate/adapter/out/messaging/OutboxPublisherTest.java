package br.com.fiap.postech.soat16.billing.estimate.adapter.out.messaging;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

import org.hibernate.reactive.mutiny.Mutiny;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import io.quarkus.hibernate.reactive.panache.Panache;
import io.smallrye.mutiny.Uni;
import io.vertx.core.Vertx;

@DisplayName("OutboxPublisher — seleção e configuração")
class OutboxPublisherTest {

    @Test
    @DisplayName("não consulta Postgres quando SNS não está configurado")
    void skipsWhenTransportIsNotConfigured() {
        var transport = mock(SnsOutboxTransport.class);
        when(transport.isConfigured()).thenReturn(false);

        assertFalse(new OutboxPublisher(transport).publishNext().await().indefinitely());
    }

    @Test
    @DisplayName("retorna false quando não há evento pendente")
    void returnsFalseWhenOutboxIsEmpty() {
        var transport = mock(SnsOutboxTransport.class);
        when(transport.isConfigured()).thenReturn(true);
        var session = mock(Mutiny.Session.class);
        @SuppressWarnings("unchecked")
        var query = mock(Mutiny.SelectionQuery.class);
        when(session.createNativeQuery(anyString(), org.mockito.ArgumentMatchers.eq(Object[].class))).thenReturn(query);
        when(query.getResultList()).thenReturn(Uni.createFrom().item(List.of()));

        try (MockedStatic<Panache> panache = mockStatic(Panache.class)) {
            panache.when(Panache::getSession).thenReturn(Uni.createFrom().item(session));
            panache.when(() -> Panache.withTransaction(org.mockito.ArgumentMatchers.<Supplier<Uni<Boolean>>>any()))
                    .thenAnswer(invocation -> invocation.<Supplier<Uni<Boolean>>>getArgument(0).get());

            assertFalse(new OutboxPublisher(transport).publishNext().await().indefinitely());
        }
    }

    @Test
    @DisplayName("publica um evento elegível e marca a linha como publicada")
    void publishesPendingEvent() throws Exception {
        var transport = mock(SnsOutboxTransport.class);
        when(transport.isConfigured()).thenReturn(true);
        when(transport.publish(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.any())).thenReturn(Uni.createFrom().voidItem());
        var session = mock(Mutiny.Session.class);
        @SuppressWarnings("unchecked")
        var select = mock(Mutiny.SelectionQuery.class);
        @SuppressWarnings("unchecked")
        var update = mock(Mutiny.Query.class);
        UUID eventId = UUID.randomUUID();
        Object[] row = { 42L, eventId, "group-1", "estimate.cancelled", "{}", "trace-1" };
        when(session.createNativeQuery(anyString(), org.mockito.ArgumentMatchers.eq(Object[].class))).thenReturn(select);
        when(select.getResultList()).thenReturn(Uni.createFrom().item(java.util.Collections.singletonList(row)));
        when(session.createNativeQuery(anyString())).thenReturn(update);
        when(update.setParameter(anyString(), org.mockito.ArgumentMatchers.any())).thenReturn(update);
        when(update.executeUpdate()).thenReturn(Uni.createFrom().item(1));

        var vertx = Vertx.vertx();
        var completed = new CountDownLatch(1);
        var result = new AtomicReference<Boolean>();
        var failure = new AtomicReference<Throwable>();
        vertx.runOnContext(ignored -> {
            try (MockedStatic<Panache> panache = mockStatic(Panache.class)) {
                panache.when(Panache::getSession).thenReturn(Uni.createFrom().item(session));
                panache.when(() -> Panache.withTransaction(org.mockito.ArgumentMatchers.<Supplier<Uni<Boolean>>>any()))
                        .thenAnswer(invocation -> invocation.<Supplier<Uni<Boolean>>>getArgument(0).get());
                new OutboxPublisher(transport).publishNext().subscribe().with(value -> {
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
            assertTrue(completed.await(Duration.ofSeconds(5).toMillis(), TimeUnit.MILLISECONDS));
        } finally {
            vertx.close().toCompletionStage().toCompletableFuture().get(5, TimeUnit.SECONDS);
        }
        if (failure.get() != null) {
            throw new AssertionError("publishNext failed", failure.get());
        }
        assertTrue(result.get());
        org.mockito.Mockito.verify(transport).publish(eventId, "group-1", "estimate.cancelled", "{}", "trace-1");
        org.mockito.Mockito.verify(update).setParameter("sequenceId", 42L);
    }

    @Test
    @DisplayName("a rotina agendada não publica quando SNS está desabilitado")
    void scheduledPublishSkipsWhenNotConfigured() throws Exception {
        var transport = mock(SnsOutboxTransport.class);
        when(transport.isConfigured()).thenReturn(false);
        var publisher = new OutboxPublisher(transport);
        var method = OutboxPublisher.class.getDeclaredMethod("scheduledPublish");
        method.setAccessible(true);

        assertTrue(((Uni<?>) method.invoke(publisher)).await().indefinitely() == null);
    }
}
