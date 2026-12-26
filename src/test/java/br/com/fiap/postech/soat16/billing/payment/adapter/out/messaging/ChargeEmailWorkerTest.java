package br.com.fiap.postech.soat16.billing.payment.adapter.out.messaging;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;

import org.hibernate.reactive.mutiny.Mutiny;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import io.quarkus.hibernate.reactive.panache.Panache;
import io.quarkus.mailer.Mail;
import io.quarkus.mailer.reactive.ReactiveMailer;
import io.smallrye.mutiny.Uni;

class ChargeEmailWorkerTest {
    @Test
    void sendsTheClaimedChargeAndMarksOutboxSent() {
        UUID chargeId = UUID.randomUUID();
        Object[] row = { chargeId, "customer@example.test", new BigDecimal("35.50"), "fake-qr" };
        var session = mock(Mutiny.Session.class);
        Mutiny.SelectionQuery<Object[]> select = mock(Mutiny.SelectionQuery.class);
        when(session.createNativeQuery(anyString(), eq(Object[].class))).thenReturn(select);
        when(select.getResultList()).thenReturn(Uni.createFrom().item(java.util.Collections.singletonList(row)));
        Mutiny.Query<Integer> claim = query(session);
        Mutiny.Query<Integer> complete = query(session);
        doReturn(claim, complete).when(session).createNativeQuery(anyString());
        when(claim.executeUpdate()).thenReturn(Uni.createFrom().item(1));
        when(complete.executeUpdate()).thenReturn(Uni.createFrom().item(1));
        var mailer = mock(ReactiveMailer.class);
        when(mailer.send(any(Mail.class))).thenReturn(Uni.createFrom().voidItem());

        try (MockedStatic<Panache> panache = mockStatic(Panache.class)) {
            panache.when(Panache::getSession).thenReturn(Uni.createFrom().item(session));
            panache.when(() -> Panache.withTransaction(org.mockito.ArgumentMatchers.<Supplier<Uni<Object>>>any()))
                    .thenAnswer(invocation -> invocation.<Supplier<Uni<Object>>>getArgument(0).get());
            new ChargeEmailWorker(mailer).run().await().indefinitely();
        }

        verify(mailer).send(any(Mail.class));
        verify(complete).setParameter("id", chargeId);
    }

    @Test
    void returnsWithoutSendingWhenOutboxIsEmpty() {
        var session = mock(Mutiny.Session.class);
        Mutiny.SelectionQuery<Object[]> select = mock(Mutiny.SelectionQuery.class);
        when(session.createNativeQuery(anyString(), eq(Object[].class))).thenReturn(select);
        when(select.getResultList()).thenReturn(Uni.createFrom().item(List.<Object[]>of()));
        var mailer = mock(ReactiveMailer.class);

        try (MockedStatic<Panache> panache = mockStatic(Panache.class)) {
            panache.when(Panache::getSession).thenReturn(Uni.createFrom().item(session));
            panache.when(() -> Panache.withTransaction(org.mockito.ArgumentMatchers.<Supplier<Uni<Object>>>any()))
                    .thenAnswer(invocation -> invocation.<Supplier<Uni<Object>>>getArgument(0).get());
            new ChargeEmailWorker(mailer).processNext().await().indefinitely();
        }

        verify(mailer, org.mockito.Mockito.never()).send(any(Mail.class));
    }

    @Test
    void requeuesOutboxWhenDeliveryFails() {
        UUID chargeId = UUID.randomUUID();
        Object[] row = { chargeId, "customer@example.test", new BigDecimal("35.50"), "fake-qr" };
        var session = mock(Mutiny.Session.class);
        Mutiny.SelectionQuery<Object[]> select = mock(Mutiny.SelectionQuery.class);
        when(session.createNativeQuery(anyString(), eq(Object[].class))).thenReturn(select);
        when(select.getResultList()).thenReturn(Uni.createFrom().item(java.util.Collections.singletonList(row)));
        Mutiny.Query<Integer> claim = query(session);
        Mutiny.Query<Integer> retry = query(session);
        doReturn(claim, retry).when(session).createNativeQuery(anyString());
        when(claim.executeUpdate()).thenReturn(Uni.createFrom().item(1));
        when(retry.executeUpdate()).thenReturn(Uni.createFrom().item(1));
        var mailer = mock(ReactiveMailer.class);
        when(mailer.send(any(Mail.class))).thenReturn(Uni.createFrom().failure(new IllegalStateException("SMTP down")));

        try (MockedStatic<Panache> panache = mockStatic(Panache.class)) {
            panache.when(Panache::getSession).thenReturn(Uni.createFrom().item(session));
            panache.when(() -> Panache.withTransaction(org.mockito.ArgumentMatchers.<Supplier<Uni<Object>>>any()))
                    .thenAnswer(invocation -> invocation.<Supplier<Uni<Object>>>getArgument(0).get());
            new ChargeEmailWorker(mailer).processNext().await().indefinitely();
        }

        verify(retry).setParameter("id", chargeId);
    }

    @SuppressWarnings({ "unchecked", "rawtypes" })
    private Mutiny.Query<Integer> query(Mutiny.Session session) {
        Mutiny.Query<Integer> query = mock(Mutiny.Query.class);
        when(query.setParameter(anyString(), any())).thenReturn(query);
        return query;
    }
}
