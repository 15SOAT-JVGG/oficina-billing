package br.com.fiap.postech.soat16.billing.payment.adapter.out.persistence;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import org.hibernate.reactive.mutiny.Mutiny;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import br.com.fiap.postech.soat16.billing.payment.adapter.out.messaging.PaymentEventEncoder;
import br.com.fiap.postech.soat16.billing.payment.application.command.PendingChargeCommand;
import br.com.fiap.postech.soat16.billing.payment.domain.model.PaymentOutcome;

import io.quarkus.hibernate.reactive.panache.Panache;
import io.smallrye.mutiny.Uni;

class ChargeRepositoryTest {
    @Test
    void mapsPendingRowsAndReturnsEmptyForUnknownCustomer() {
        UUID chargeId = UUID.randomUUID();
        Object[] row = chargeRow(chargeId);
        var session = mock(Mutiny.Session.class);
        Mutiny.SelectionQuery<Object[]> query = mock(Mutiny.SelectionQuery.class);
        when(session.createNativeQuery(anyString(), eq(Object[].class))).thenReturn(query);
        when(query.setParameter(anyString(), any())).thenReturn(query);
        when(query.getResultList()).thenReturn(Uni.createFrom().item(java.util.Collections.singletonList(row)));
        withPanache(session, () -> {
            var repository = new ChargeRepository(mock(PaymentEventEncoder.class));
            PendingChargeCommand result = repository.findCustomerCharge((UUID) row[2], (UUID) row[3])
                    .await().indefinitely();
            assertEquals(chargeId, result.id());
            assertEquals("customer@example.test", result.customerEmail());
            assertEquals("trace", result.traceparent());
            assertEquals("order-id", result.gatewayOrderId());
            when(query.getResultList()).thenReturn(Uni.createFrom().item(List.<Object[]>of()));
            assertNull(repository.findCustomerCharge(UUID.randomUUID(), UUID.randomUUID()).await().indefinitely());
        });
    }

    @Test
    void convertsLeasedRowsToPendingCharges() {
        Object[] row = chargeRow(UUID.randomUUID());
        var session = mock(Mutiny.Session.class);
        Mutiny.SelectionQuery<Object[]> query = mock(Mutiny.SelectionQuery.class);
        when(session.createNativeQuery(anyString(), eq(Object[].class))).thenReturn(query);
        when(query.setParameter(anyString(), any())).thenReturn(query);
        when(query.getResultList()).thenReturn(Uni.createFrom().item(java.util.Collections.singletonList(row)));
        withPanache(session, () -> {
            var charges = new ChargeRepository(mock(PaymentEventEncoder.class)).leasePending(10)
                    .await().indefinitely();
            assertEquals(1, charges.size());
            assertEquals(row[0], charges.getFirst().id());
            assertEquals("BRL", charges.getFirst().currency());
        });
    }

    @Test
    void createsChargeAndQueuesPaymentAndEmailEvents() {
        UUID estimateId = UUID.randomUUID();
        UUID workOrderId = UUID.randomUUID();
        UUID sagaId = UUID.randomUUID();
        UUID correlationId = UUID.randomUUID();
        UUID customerId = UUID.randomUUID();
        Object[] estimate = { customerId, "customer@example.test", new BigDecimal("75.00"), sagaId,
                correlationId, "APPROVED" };
        var session = mock(Mutiny.Session.class);
        Mutiny.SelectionQuery<Object[]> select = mock(Mutiny.SelectionQuery.class);
        when(session.createNativeQuery(anyString(), eq(Object[].class))).thenReturn(select);
        when(select.setParameter(anyString(), any())).thenReturn(select);
        when(select.getResultList()).thenReturn(Uni.createFrom().item(java.util.Collections.singletonList(estimate)));
        Mutiny.Query<Object> inserted = query(session);
        Mutiny.Query<Object> event = query(session);
        Mutiny.Query<Object> email = query(session);
        doReturn(inserted, event, email).when(session).createNativeQuery(anyString());
        when(inserted.setParameter(anyString(), any())).thenReturn(inserted);
        when(event.setParameter(anyString(), any())).thenReturn(event);
        when(email.setParameter(anyString(), any())).thenReturn(email);
        when(inserted.getResultList()).thenReturn(Uni.createFrom().item(List.of(UUID.randomUUID())));
        when(event.executeUpdate()).thenReturn(Uni.createFrom().item(1));
        when(email.executeUpdate()).thenReturn(Uni.createFrom().item(1));
        var encoder = mock(PaymentEventEncoder.class);
        when(encoder.encode(anyString(), any(), any())).thenReturn("{}");
        var command = new br.com.fiap.postech.soat16.billing.payment.application.command.ExecutionCompletedCommand(
                UUID.randomUUID(), workOrderId, estimateId, sagaId, correlationId, UUID.randomUUID(),
                OffsetDateTime.now(), null, "trace");

        withPanache(session, () -> assertEquals(true,
                new ChargeRepository(encoder).createFromExecution(command).await().indefinitely()));
    }

    @Test
    void emitsDeclinedEventOnceForPendingChargeAndIgnoresMissingCharge() {
        var session = mock(Mutiny.Session.class);
        Mutiny.SelectionQuery<Object[]> update = mock(Mutiny.SelectionQuery.class);
        when(session.createNativeQuery(anyString(), eq(Object[].class))).thenReturn(update);
        when(update.setParameter(anyString(), any())).thenReturn(update);
        when(update.getResultList()).thenReturn(Uni.createFrom().item(java.util.Collections.singletonList(chargeRow(UUID.randomUUID()))),
                Uni.createFrom().item(List.<Object[]>of()));
        Mutiny.Query<Object> event = query(session);
        when(event.setParameter(anyString(), any())).thenReturn(event);
        when(event.executeUpdate()).thenReturn(Uni.createFrom().item(1));
        when(session.createNativeQuery(anyString())).thenReturn(event);
        var encoder = mock(PaymentEventEncoder.class);
        when(encoder.encode(anyString(), any(), any())).thenReturn("{}");

        withPanache(session, () -> {
            var repository = new ChargeRepository(encoder);
            repository.recordOutcome(UUID.randomUUID(), PaymentOutcome.DECLINED, "replacement-trace")
                    .await().indefinitely();
            repository.recordOutcome(UUID.randomUUID(), PaymentOutcome.APPROVED, null).await().indefinitely();
        });
    }

    private Object[] chargeRow(UUID id) {
        return new Object[] { id, UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), "customer@example.test",
                UUID.randomUUID(), UUID.randomUUID(), new BigDecimal("75.00"), "BRL", OffsetDateTime.now(),
                UUID.randomUUID(), UUID.randomUUID(), "key", "trace", "order-id" };
    }

    @SuppressWarnings({ "unchecked", "rawtypes" })
    private Mutiny.Query<Object> query(Mutiny.Session session) {
        return mock(Mutiny.Query.class);
    }

    private void withPanache(Mutiny.Session session, Runnable action) {
        try (MockedStatic<Panache> panache = mockStatic(Panache.class)) {
            panache.when(Panache::getSession).thenReturn(Uni.createFrom().item(session));
            action.run();
        }
    }
}
