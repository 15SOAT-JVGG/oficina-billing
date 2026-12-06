package br.com.fiap.postech.soat16.billing.estimate.adapter.out.messaging;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.OffsetDateTime;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;

import org.hibernate.reactive.mutiny.Mutiny;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import com.fasterxml.jackson.databind.ObjectMapper;

import br.com.fiap.postech.soat16.billing.estimate.adapter.out.security.DecisionTokenSignerAdapter;

import io.quarkus.hibernate.reactive.panache.Panache;
import io.quarkus.mailer.reactive.ReactiveMailer;
import io.smallrye.mutiny.Uni;

class EstimateNotificationWorkerTest {
    @Test
    void completesWithoutWorkWhenEmailOutboxIsEmpty() {
        Mutiny.Session session = mock(Mutiny.Session.class);
        Mutiny.SelectionQuery<Object[]> select = mock(Mutiny.SelectionQuery.class);
        when(session.createNativeQuery(anyString(), eq(Object[].class))).thenReturn(select);
        when(select.getResultList()).thenReturn(Uni.createFrom().item(List.of()));

        try (MockedStatic<Panache> panache = mockStatic(Panache.class)) {
            panache.when(Panache::getSession).thenReturn(Uni.createFrom().item(session));
            stubTransaction(panache);
            assertDoesNotThrow(() -> worker(mock(ReactiveMailer.class), mock(DecisionTokenSignerAdapter.class))
                    .processNext().await().indefinitely());
        }
    }

    @Test
    void sendsEmailAndPersistsSentEventForClaimedJob() {
        UUID estimateId = UUID.randomUUID();
        UUID workOrderId = UUID.randomUUID();
        UUID sagaId = UUID.randomUUID();
        UUID correlationId = UUID.randomUUID();
        UUID reservationEventId = UUID.randomUUID();
        UUID approveToken = UUID.randomUUID();
        UUID rejectToken = UUID.randomUUID();
        Object[] row = { estimateId, workOrderId, "customer@example.test", sagaId, correlationId,
                reservationEventId, OffsetDateTime.now().plusDays(7), approveToken, rejectToken, "traceparent" };
        var session = mock(Mutiny.Session.class);
        Mutiny.SelectionQuery<Object[]> select = mock(Mutiny.SelectionQuery.class);
        when(session.createNativeQuery(anyString(), eq(Object[].class))).thenReturn(select);
        when(select.getResultList()).thenReturn(Uni.createFrom().item(Collections.singletonList(row)));
        Mutiny.Query<Integer> claim = query(session, 0);
        Mutiny.Query<Integer> estimate = query(session, 1);
        Mutiny.Query<Integer> event = query(session, 2);
        Mutiny.Query<Integer> sent = query(session, 3);
        doReturn(claim, estimate, event, sent).when(session).createNativeQuery(anyString());
        when(claim.executeUpdate()).thenReturn(Uni.createFrom().item(1));
        when(estimate.executeUpdate()).thenReturn(Uni.createFrom().item(1));
        when(event.executeUpdate()).thenReturn(Uni.createFrom().item(1));
        when(sent.executeUpdate()).thenReturn(Uni.createFrom().item(1));
        var mailer = mock(ReactiveMailer.class);
        when(mailer.send(any())).thenReturn(Uni.createFrom().voidItem());
        var signer = mock(DecisionTokenSignerAdapter.class);
        when(signer.issue(approveToken, "APPROVE")).thenReturn("approve-link");
        when(signer.issue(rejectToken, "REJECT")).thenReturn("reject-link");

        try (MockedStatic<Panache> panache = mockStatic(Panache.class)) {
            panache.when(Panache::getSession).thenReturn(Uni.createFrom().item(session));
            stubTransaction(panache);
            worker(mailer, signer).processNext().await().indefinitely();
        }

        verify(mailer).send(any());
        verify(signer).issue(approveToken, "APPROVE");
        verify(signer).issue(rejectToken, "REJECT");
        verify(event).setParameter(eq("payload"), anyString());
    }

    @Test
    void schedulesRetryWhenEmailDeliveryFails() {
        UUID estimateId = UUID.randomUUID();
        Object[] row = { estimateId, UUID.randomUUID(), "customer@example.test", UUID.randomUUID(), UUID.randomUUID(),
                UUID.randomUUID(), OffsetDateTime.now().plusDays(7), UUID.randomUUID(), UUID.randomUUID(), null };
        var session = mock(Mutiny.Session.class);
        Mutiny.SelectionQuery<Object[]> select = mock(Mutiny.SelectionQuery.class);
        when(session.createNativeQuery(anyString(), eq(Object[].class))).thenReturn(select);
        when(select.getResultList()).thenReturn(Uni.createFrom().item(Collections.singletonList(row)));
        Mutiny.Query<Integer> claim = query(session, 0);
        Mutiny.Query<Integer> retry = query(session, 1);
        doReturn(claim, retry).when(session).createNativeQuery(anyString());
        when(claim.executeUpdate()).thenReturn(Uni.createFrom().item(1));
        when(retry.executeUpdate()).thenReturn(Uni.createFrom().item(1));
        var mailer = mock(ReactiveMailer.class);
        when(mailer.send(any())).thenReturn(Uni.createFrom().failure(new IllegalStateException("SMTP unavailable")));
        var signer = mock(DecisionTokenSignerAdapter.class);
        when(signer.issue(any(), anyString())).thenReturn("decision-link");

        try (MockedStatic<Panache> panache = mockStatic(Panache.class)) {
            panache.when(Panache::getSession).thenReturn(Uni.createFrom().item(session));
            stubTransaction(panache);
            assertDoesNotThrow(() -> worker(mailer, signer).processNext().await().indefinitely());
        }

        verify(retry).setParameter("id", estimateId);
    }

    private EstimateNotificationWorker worker(ReactiveMailer mailer, DecisionTokenSignerAdapter signer) {
        var worker = new EstimateNotificationWorker(mailer, signer, new ObjectMapper());
        worker.baseUrl = "https://decisions.example.test";
        return worker;
    }

    @SuppressWarnings("unchecked")
    private Mutiny.Query<Integer> query(Mutiny.Session session, int call) {
        Mutiny.Query<Integer> query = mock(Mutiny.Query.class);
        when(query.setParameter(anyString(), any())).thenReturn(query);
        return query;
    }

    @SuppressWarnings({ "unchecked", "rawtypes" })
    private void stubTransaction(MockedStatic<Panache> panache) {
        panache.when(() -> Panache.withTransaction(org.mockito.ArgumentMatchers.<Supplier<Uni<Object>>>any()))
                .thenAnswer(invocation -> invocation.<Supplier<Uni<Object>>>getArgument(0).get());
    }
}
