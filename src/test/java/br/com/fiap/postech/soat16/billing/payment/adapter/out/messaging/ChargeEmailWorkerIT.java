package br.com.fiap.postech.soat16.billing.payment.adapter.out.messaging;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.UUID;
import java.util.function.Supplier;

import jakarta.inject.Inject;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import br.com.fiap.postech.soat16.billing.payment.adapter.in.messaging.PaymentWorkflowTestProfile;
import br.com.fiap.postech.soat16.billing.payment.application.PaymentService;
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
@DisplayName("ChargeEmailWorker — e-mail do QR vigente")
class ChargeEmailWorkerIT {
    @Inject ChargeEmailWorker emails;
    @Inject PaymentService payments;

    private final UUID chargeId = UUID.randomUUID();
    private final String orderId = "ORD-" + chargeId;

    @BeforeEach
    void seedChargeWithOrder() {
        UUID estimateId = UUID.randomUUID();
        UUID workOrderId = UUID.randomUUID();
        execute("UPDATE oficina_billing.billing_charge_email_outbox SET status = 'SENT'");
        execute("""
                INSERT INTO oficina_billing.estimate
                    (estimate_id, work_order_id, customer_id, customer_email, opening_event_id, saga_id,
                     correlation_id, total_amount, created_at, status, decision)
                VALUES ('%s', '%s', gen_random_uuid(), 'email-worker@example.invalid', gen_random_uuid(),
                        gen_random_uuid(), gen_random_uuid(), 125.50, now(), 'APPROVED', 'APPROVED')
                """.formatted(estimateId, workOrderId));
        execute("""
                INSERT INTO oficina_billing.payment_charge
                    (charge_id, estimate_id, work_order_id, customer_id, customer_email, saga_id, correlation_id,
                     execution_event_id, charge_issued_event_id, idempotency_key, amount, currency, status,
                     created_at, gateway_order_id, qr_data, gateway_lease_until)
                SELECT '%s', estimate_id, work_order_id, customer_id, customer_email, saga_id, correlation_id,
                       gen_random_uuid(), gen_random_uuid(), CAST(work_order_id AS text), 125.50, 'BRL', 'PENDING',
                       now(), '%s', 'first-qr', 'infinity'
                FROM oficina_billing.estimate WHERE estimate_id = '%s'
                """.formatted(chargeId, orderId, estimateId));
        execute("INSERT INTO oficina_billing.billing_charge_email_outbox (charge_id) VALUES ('" + chargeId + "')");
    }

    @Test
    @DisplayName("envio concluído marca o e-mail como enviado")
    void completesCurrentDelivery() {
        var job = await(emails::claim);
        await(() -> emails.complete(job));

        assertEquals("SENT", emailStatus());
    }

    @Test
    @DisplayName("envio lento do QR antigo não engole o e-mail da order nova")
    void staleDeliveryKeepsNewEmailPending() {
        var stale = await(emails::claim);
        await(() -> payments.discardGatewayOrder(chargeId, orderId));

        await(() -> emails.complete(stale));

        assertEquals("PENDING", emailStatus());
    }

    // Banco compartilhado com outros *IT: a cobrança não pode sobrar disponível para o lote deles.
    @AfterEach
    void keepChargeOutOfOtherBatches() {
        execute("UPDATE oficina_billing.payment_charge SET gateway_lease_until = 'infinity' WHERE charge_id = '"
                + chargeId + "'");
    }

    private String emailStatus() {
        return await(() -> Panache.withSession(() -> Panache.getSession().flatMap(session -> session.createNativeQuery(
                "SELECT status FROM oficina_billing.billing_charge_email_outbox WHERE charge_id='" + chargeId + "'")
                .getSingleResult().map(Object::toString))));
    }

    private static void execute(String sql) {
        await(() -> Panache.withTransaction(() -> Panache.getSession()
                .flatMap(session -> session.createNativeQuery(sql).executeUpdate())));
    }

    private static <T> T await(Supplier<Uni<T>> action) {
        try {
            return VertxContextSupport.subscribeAndAwait(action);
        } catch (Throwable exception) {
            throw new IllegalStateException("Falha ao aguardar operação reativa", exception);
        }
    }
}
