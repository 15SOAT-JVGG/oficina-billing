package br.com.fiap.postech.soat16.billing.estimate.adapter.out.messaging;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;

import org.hibernate.reactive.mutiny.Mutiny;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import io.quarkus.hibernate.reactive.panache.Panache;
import io.smallrye.mutiny.Uni;

class EstimateExpirationWorkerTest {
    private static final Instant NOW = Instant.parse("2026-12-06T15:00:00Z");

    @Test
    void expiresDueEstimateAndWritesOnlyOneDurableEvent() {
        UUID estimateId = UUID.randomUUID();
        UUID secondEstimateId = UUID.randomUUID();
        UUID workOrderId = UUID.randomUUID();
        UUID sagaId = UUID.randomUUID();
        UUID correlationId = UUID.randomUUID();
        UUID sentEventId = UUID.randomUUID();
        UUID secondSentEventId = UUID.randomUUID();
        Object[] due = { estimateId, workOrderId, sagaId, correlationId, sentEventId };
        Object[] secondDue = { secondEstimateId, UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                secondSentEventId };
        Mutiny.Session session = mock(Mutiny.Session.class);
        Mutiny.Query<Object[]> select = mock(Mutiny.Query.class);
        when(session.createNativeQuery(anyString(), eq(Object[].class))).thenReturn(select);
        when(select.setParameter(eq("now"), any())).thenReturn(select);
        when(select.getResultList()).thenReturn(Uni.createFrom().item(List.<Object[]>of(due, secondDue)),
                Uni.createFrom().item(List.of()));
        Mutiny.Query<Integer> update = updateQuery();
        Mutiny.Query<Integer> secondUpdate = updateQuery();
        Mutiny.Query<Integer> outbox = updateQuery();
        Mutiny.Query<Integer> secondOutbox = updateQuery();
        doReturn(update, outbox, secondUpdate, secondOutbox).when(session).createNativeQuery(anyString());
        when(update.executeUpdate()).thenReturn(Uni.createFrom().item(1));
        when(secondUpdate.executeUpdate()).thenReturn(Uni.createFrom().item(1));
        when(outbox.executeUpdate()).thenReturn(Uni.createFrom().item(1));
        when(secondOutbox.executeUpdate()).thenReturn(Uni.createFrom().item(1));

        try (MockedStatic<Panache> panache = mockStatic(Panache.class)) {
            panache.when(Panache::getSession).thenReturn(Uni.createFrom().item(session));
            panache.when(() -> Panache.withTransaction(org.mockito.ArgumentMatchers.<Supplier<Uni<Object>>>any()))
                    .thenAnswer(invocation -> invocation.<Supplier<Uni<Object>>>getArgument(0).get());
            var worker = new EstimateExpirationWorker(Clock.fixed(NOW, ZoneOffset.UTC));
            worker.processNext().await().indefinitely();
            worker.processNext().await().indefinitely();
        }

        verify(update, times(1)).executeUpdate();
        verify(secondUpdate, times(1)).executeUpdate();
        verify(outbox, times(1)).executeUpdate();
        verify(secondOutbox, times(1)).executeUpdate();
        verify(select, times(2)).getResultList();
        verify(outbox).setParameter("causation", sentEventId.toString());
        verify(outbox).setParameter("estimate", estimateId.toString());
        verify(secondOutbox).setParameter("causation", secondSentEventId.toString());
        verify(secondOutbox).setParameter("estimate", secondEstimateId.toString());
    }

    @SuppressWarnings("unchecked")
    private Mutiny.Query<Integer> updateQuery() {
        Mutiny.Query<Integer> query = mock(Mutiny.Query.class);
        when(query.setParameter(anyString(), any())).thenReturn(query);
        return query;
    }
}
