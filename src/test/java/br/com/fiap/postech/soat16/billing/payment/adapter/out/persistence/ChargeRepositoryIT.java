package br.com.fiap.postech.soat16.billing.payment.adapter.out.persistence;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;
import java.util.function.Supplier;

import jakarta.inject.Inject;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import br.com.fiap.postech.soat16.billing.payment.adapter.in.messaging.PaymentWorkflowTestProfile;
import br.com.fiap.postech.soat16.billing.payment.application.command.ExecutionCompletedCommand;
import br.com.fiap.postech.soat16.billing.payment.application.command.PendingChargeCommand;
import br.com.fiap.postech.soat16.billing.payment.domain.model.PaymentOutcome;
import br.com.fiap.postech.soat16.billing.shared.test.infrastructure.PostgresTestResource;

import io.quarkus.hibernate.reactive.panache.Panache;
import io.quarkus.test.common.QuarkusTestResource;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.TestProfile;
import io.quarkus.vertx.VertxContextSupport;
import io.smallrye.mutiny.Uni;

@QuarkusTest
@TestProfile(PaymentWorkflowTestProfile.class)
@QuarkusTestResource(PostgresTestResource.class)
@DisplayName("ChargeRepository — persistência idempotente de cobrança")
class ChargeRepositoryIT {
    private static final String CUSTOMER_EMAIL = "billing-repository@example.invalid";

    @Inject ChargeRepository charges;

    @Test
    @DisplayName("persiste charge/outboxes, aplica resultado e expõe a cobrança do cliente")
    void persistsChargeEventsAndGatewayOutcome() {
        ExecutionCompletedCommand command = command(null);
        seedEstimate(command, CUSTOMER_EMAIL, "APPROVED");

        assertTrue(transaction(() -> charges.createFromExecution(command)));
        assertFalse(transaction(() -> charges.createFromExecution(command)));
        assertEquals(1L, scalar("SELECT count(*) FROM oficina_billing.payment_charge WHERE work_order_id='"
                + command.workOrderId() + "' AND amount=125.50 AND currency='BRL' AND status='PENDING'"));
        assertEquals(1L, scalar("SELECT count(*) FROM oficina_billing.billing_charge_email_outbox WHERE charge_id IN "
                + "(SELECT charge_id FROM oficina_billing.payment_charge WHERE work_order_id='"
                + command.workOrderId() + "')"));
        assertEquals(1L, scalar("SELECT count(*) FROM oficina_billing.billing_event_outbox WHERE work_order_id='"
                + command.workOrderId() + "' AND event_type='billing.charge-issued'"));

        PendingChargeCommand charge = withSession(() -> charges.findCustomerCharge(command.workOrderId(),
                customerId(command)));
        assertEquals(CUSTOMER_EMAIL, charge.customerEmail());
        assertEquals(command.eventId(), charge.executionEventId());
        assertNull(withSession(() -> charges.findCustomerCharge(command.workOrderId(), UUID.randomUUID())));

        var leased = transaction(() -> charges.leasePending(1));
        assertEquals(1, leased.size());
        assertEquals(charge.id(), leased.getFirst().id());
        assertEquals(1L, scalar("SELECT gateway_attempts FROM oficina_billing.payment_charge WHERE charge_id='"
                + charge.id() + "'"));

        transaction(() -> charges.recordOutcome(charge.id(), PaymentOutcome.APPROVED, "00-test-trace"));
        transaction(() -> charges.recordOutcome(charge.id(), PaymentOutcome.APPROVED, "00-test-trace"));
        assertEquals("PAID", scalarText("SELECT status FROM oficina_billing.payment_charge WHERE charge_id='"
                + charge.id() + "'"));
        assertEquals(1L, scalar("SELECT count(*) FROM oficina_billing.billing_event_outbox WHERE work_order_id='"
                + command.workOrderId() + "' AND event_type='payment.confirmed'"));
    }

    @Test
    @DisplayName("valida existência, aprovação, valor e correlação da estimate")
    void rejectsExecutionAgainstInvalidEstimate() {
        ExecutionCompletedCommand unknown = command(null);
        assertThrows(IllegalStateException.class, () -> transaction(() -> charges.createFromExecution(unknown)));

        ExecutionCompletedCommand pending = command(null);
        seedEstimate(pending, CUSTOMER_EMAIL, "WAITING_APPROVAL");
        assertThrows(IllegalStateException.class, () -> transaction(() -> charges.createFromExecution(pending)));

        ExecutionCompletedCommand zeroAmount = command(BigDecimal.ZERO);
        seedEstimate(zeroAmount, CUSTOMER_EMAIL, "APPROVED");
        assertThrows(IllegalArgumentException.class,
                () -> transaction(() -> charges.createFromExecution(zeroAmount)));

        ExecutionCompletedCommand wrongSagaBase = command(null);
        seedEstimate(wrongSagaBase, CUSTOMER_EMAIL, "APPROVED");
        ExecutionCompletedCommand wrongSaga = new ExecutionCompletedCommand(UUID.randomUUID(),
                wrongSagaBase.workOrderId(), wrongSagaBase.estimateId(), UUID.randomUUID(),
                wrongSagaBase.correlationId(), UUID.randomUUID(),
                OffsetDateTime.now(), null, "trace");
        ExecutionCompletedCommand wrongCorrelationBase = command(null);
        seedEstimate(wrongCorrelationBase, CUSTOMER_EMAIL, "APPROVED");
        ExecutionCompletedCommand wrongCorrelation = new ExecutionCompletedCommand(UUID.randomUUID(),
                wrongCorrelationBase.workOrderId(), wrongCorrelationBase.estimateId(), wrongCorrelationBase.sagaId(),
                UUID.randomUUID(), UUID.randomUUID(), OffsetDateTime.now(), null, "trace");
        assertThrows(IllegalArgumentException.class,
                () -> transaction(() -> charges.createFromExecution(wrongSaga)));
        assertThrows(IllegalArgumentException.class,
                () -> transaction(() -> charges.createFromExecution(wrongCorrelation)));
    }

    @Test
    @DisplayName("persiste o valor final, recusa pagamento e ignora resultado duplicado")
    void usesExecutionAmountAndDeclinesOnce() {
        ExecutionCompletedCommand command = command(new BigDecimal("143.75"));
        seedEstimate(command, CUSTOMER_EMAIL, "APPROVED");
        assertTrue(transaction(() -> charges.createFromExecution(command)));

        PendingChargeCommand charge = withSession(() -> charges.findCustomerCharge(command.workOrderId(),
                customerId(command)));
        assertEquals(new BigDecimal("143.75"), charge.amount());
        transaction(() -> charges.recordOutcome(charge.id(), PaymentOutcome.DECLINED, "00-test-trace"));
        transaction(() -> charges.recordOutcome(charge.id(), PaymentOutcome.DECLINED, "00-test-trace"));

        assertEquals("DECLINED", scalarText("SELECT status FROM oficina_billing.payment_charge WHERE charge_id='"
                + charge.id() + "'"));
        assertEquals(1, scalar("SELECT count(*) FROM oficina_billing.billing_event_outbox WHERE work_order_id='"
                + command.workOrderId() + "' AND event_type='payment.declined'"));
    }

    private void seedEstimate(ExecutionCompletedCommand command, String email, String status) {
        await(() -> Panache.withTransaction(() -> Panache.getSession().flatMap(session -> session.createNativeQuery("""
                INSERT INTO oficina_billing.estimate
                    (estimate_id, work_order_id, customer_id, customer_email, opening_event_id, saga_id,
                     correlation_id, total_amount, created_at, status, decision)
                VALUES (:estimate, :work, :customer, :email, :opening, :saga, :correlation,
                        125.50, :created, :status, 'APPROVED')
                """).setParameter("estimate", command.estimateId()).setParameter("work", command.workOrderId())
                .setParameter("customer", customerId(command)).setParameter("email", email)
                .setParameter("opening", UUID.randomUUID()).setParameter("saga", command.sagaId())
                .setParameter("correlation", command.correlationId()).setParameter("created", OffsetDateTime.now())
                .setParameter("status", status).executeUpdate().replaceWithVoid())));
    }

    private ExecutionCompletedCommand command(BigDecimal amount) {
        return new ExecutionCompletedCommand(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                UUID.randomUUID(), UUID.randomUUID(), OffsetDateTime.now(), amount, "00-test-trace");
    }

    private UUID customerId(ExecutionCompletedCommand command) {
        return UUID.nameUUIDFromBytes(command.estimateId().toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }

    private long scalar(String sql) {
        return ((Number) withSession(() -> Panache.getSession().flatMap(session ->
                session.createNativeQuery(sql).getSingleResult()))).longValue();
    }

    private String scalarText(String sql) {
        return withSession(() -> Panache.getSession().flatMap(session -> session.createNativeQuery(sql)
                .getSingleResult().map(Object::toString)));
    }

    private <T> T transaction(Supplier<Uni<T>> action) {
        return await(() -> Panache.withTransaction(action));
    }

    private <T> T withSession(Supplier<Uni<T>> action) {
        return await(() -> Panache.withSession(action));
    }

    private static <T> T await(Supplier<Uni<T>> action) {
        try {
            return VertxContextSupport.subscribeAndAwait(action::get);
        } catch (RuntimeException exception) {
            throw exception;
        } catch (Throwable exception) {
            throw new IllegalStateException("Falha ao aguardar operação reativa de integração", exception);
        }
    }
}
