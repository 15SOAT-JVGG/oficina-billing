package br.com.fiap.postech.soat16.billing.estimate.adapter.out.messaging;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.time.OffsetDateTime;
import java.util.UUID;
import java.util.function.Supplier;

import jakarta.inject.Inject;

import org.junit.jupiter.api.Test;

import br.com.fiap.postech.soat16.billing.shared.test.infrastructure.DecisionTokenFailureTestResource;
import br.com.fiap.postech.soat16.billing.shared.test.infrastructure.OutboxEventContract;
import br.com.fiap.postech.soat16.billing.shared.test.infrastructure.PostgresTestResource;

import io.quarkus.hibernate.reactive.panache.Panache;
import io.quarkus.test.common.QuarkusTestResource;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.TestProfile;
import io.quarkus.vertx.VertxContextSupport;
import io.smallrye.mutiny.Uni;

@QuarkusTest
@TestProfile(DecisionWorkerFailureProfile.class)
@QuarkusTestResource(PostgresTestResource.class)
@QuarkusTestResource(DecisionTokenFailureTestResource.class)
class EstimateNotificationWorkerIT {
    @Inject EstimateNotificationWorker worker;

    @Test
    void smtpFailureLeavesDurableJobPendingForRetryWithoutPublishingSentEvent() {
        FailingReactiveMailer.setFailing(true);
        UUID estimateId = UUID.randomUUID();
        UUID workOrderId = UUID.randomUUID();
        UUID sagaId = UUID.randomUUID();
        UUID correlationId = UUID.randomUUID();
        UUID reservationEventId = UUID.randomUUID();
        UUID approveTokenId = UUID.randomUUID();
        UUID rejectTokenId = UUID.randomUUID();
        seed(estimateId, workOrderId, sagaId, correlationId, reservationEventId, approveTokenId, rejectTokenId);
        assertEquals(1L, scalar("SELECT count(*) FROM oficina_billing.billing_email_outbox WHERE estimate_id='"
                + estimateId + "' AND status='PENDING'"));

        await(() -> worker.processNext());

        assertEquals(1L, scalar("SELECT attempts FROM oficina_billing.billing_email_outbox WHERE estimate_id='"
                + estimateId + "'"));
        assertEquals("PENDING|SMTP delivery failed|1", scalarText("SELECT status || '|' || "
                + "COALESCE(last_error, '') || '|' || attempts FROM oficina_billing.billing_email_outbox "
                + "WHERE estimate_id='" + estimateId + "'"));
        assertEquals(0L, scalar("SELECT count(*) FROM oficina_billing.billing_event_outbox WHERE work_order_id='"
                + workOrderId + "' AND event_type='estimate.sent-to-customer'"));
        assertEquals(1L, scalar("SELECT count(*) FROM oficina_billing.estimate WHERE estimate_id='" + estimateId
                + "' AND status='PENDING_NOTIFICATION'"));
    }

    @Test
    void successfulSmtpMovesEstimateToDecisionAndPublishesTokenFreeEvent() {
        FailingReactiveMailer.setFailing(false);
        UUID estimateId = UUID.randomUUID();
        UUID workOrderId = UUID.randomUUID();
        UUID sagaId = UUID.randomUUID();
        UUID correlationId = UUID.randomUUID();
        seed(estimateId, workOrderId, sagaId, correlationId, UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID());

        await(() -> worker.processNext());

        assertEquals(1L, scalar("SELECT count(*) FROM oficina_billing.billing_email_outbox WHERE estimate_id='"
                + estimateId + "' AND status='SENT'"));
        assertEquals(1L, scalar("SELECT count(*) FROM oficina_billing.estimate WHERE estimate_id='" + estimateId
                + "' AND status='WAITING_APPROVAL'"));
        assertEquals(1L, scalar("SELECT count(*) FROM oficina_billing.billing_event_outbox WHERE work_order_id='"
                + workOrderId + "' AND event_type='estimate.sent-to-customer' AND payload::text NOT LIKE '%token%'"));
        OutboxEventContract.assertPublishable(workOrderId, "estimate.sent-to-customer");
    }

    private void seed(UUID estimateId, UUID workOrderId, UUID sagaId, UUID correlationId, UUID reservationEventId,
            UUID approveTokenId, UUID rejectTokenId) {
        OffsetDateTime now = OffsetDateTime.now();
        await(() -> Panache.withTransaction(() -> Panache.getSession().flatMap(session -> {
            var estimate = session.createNativeQuery("""
                INSERT INTO oficina_billing.estimate
                  (estimate_id, work_order_id, customer_id, customer_email, opening_event_id, saga_id,
                   correlation_id, total_amount, created_at, status, reservation_event_id, decision_expires_at)
                VALUES (:id, :work, :customer, 'customer@example.test', :opening, :saga, :correlation,
                        10, :now, 'PENDING_NOTIFICATION', :reservation, :expires)
                """).setParameter("id", estimateId).setParameter("work", workOrderId)
                .setParameter("customer", UUID.randomUUID()).setParameter("opening", UUID.randomUUID())
                .setParameter("saga", sagaId).setParameter("correlation", correlationId).setParameter("now", now)
                .setParameter("reservation", reservationEventId).setParameter("expires", now.plusDays(7))
                .executeUpdate();
            return estimate.chain(ignored -> session.createNativeQuery("""
                INSERT INTO oficina_billing.estimate_decision_token (token_id, estimate_id, action, issued_at, expires_at)
                VALUES (:approve, :id, 'APPROVE', :now, :expires), (:reject, :id, 'REJECT', :now, :expires)
                """).setParameter("approve", approveTokenId).setParameter("reject", rejectTokenId)
                .setParameter("id", estimateId).setParameter("now", now).setParameter("expires", now.plusDays(7))
                .executeUpdate()).chain(ignored -> session.createNativeQuery("""
                INSERT INTO oficina_billing.billing_email_outbox (estimate_id, traceparent, created_at)
                VALUES (:id, '00-11111111111111111111111111111111-2222222222222222-01', now())
                """).setParameter("id", estimateId).executeUpdate()).replaceWithVoid();
        })));
    }

    private static long scalar(String sql) {
        Object result = await(() -> Panache.withSession(() -> Panache.getSession().flatMap(session ->
                session.createNativeQuery(sql).getSingleResult())));
        return ((Number) result).longValue();
    }

    private static String scalarText(String sql) {
        Object result = await(() -> Panache.withSession(() -> Panache.getSession().flatMap(session ->
                session.createNativeQuery(sql).getSingleResult())));
        return result.toString();
    }

    private static <T> T await(Supplier<Uni<T>> action) {
        try { return VertxContextSupport.subscribeAndAwait(action::get); }
        catch (Throwable error) { throw new IllegalStateException(error); }
    }
}
