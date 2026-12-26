package br.com.fiap.postech.soat16.billing.payment.adapter.out.persistence;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import jakarta.enterprise.context.ApplicationScoped;

import br.com.fiap.postech.soat16.billing.payment.adapter.out.messaging.PaymentEventEncoder;
import br.com.fiap.postech.soat16.billing.payment.application.command.ExecutionCompletedCommand;
import br.com.fiap.postech.soat16.billing.payment.application.command.PendingChargeCommand;
import br.com.fiap.postech.soat16.billing.payment.application.port.out.ChargePersistencePort;
import br.com.fiap.postech.soat16.billing.payment.domain.model.PaymentOutcome;

import io.quarkus.hibernate.reactive.panache.Panache;
import io.smallrye.mutiny.Uni;
import lombok.RequiredArgsConstructor;

@ApplicationScoped
@RequiredArgsConstructor
public class ChargeRepository implements ChargePersistencePort {
    private static final String CURRENCY = "BRL";
    private final PaymentEventEncoder encoder;

    @Override
    public Uni<Boolean> createFromExecution(ExecutionCompletedCommand command) {
        return Panache.getSession().flatMap(session -> session.createNativeQuery("""
                SELECT e.customer_id, e.customer_email, e.total_amount,
                       e.saga_id, e.correlation_id, e.status
                FROM oficina_billing.estimate e
                WHERE e.estimate_id = :estimateId AND e.work_order_id = :workOrderId
                """, Object[].class).setParameter("estimateId", command.estimateId())
                .setParameter("workOrderId", command.workOrderId()).getResultList().flatMap(rows -> {
            if (rows.isEmpty()) {
                return Uni.createFrom().failure(new IllegalStateException("Approved estimate was not found"));
            }
            Object[] estimate = rows.getFirst();
            if (!"APPROVED".equals(estimate[5])) {
                return Uni.createFrom().failure(new IllegalStateException("Estimate is not approved"));
            }
            var amount = command.finalAmount() == null ? (java.math.BigDecimal) estimate[2] : command.finalAmount();
            if (amount.signum() <= 0) {
                return Uni.createFrom().failure(new IllegalArgumentException("Charge amount must be positive"));
            }
            if (!command.sagaId().equals(estimate[3]) || !command.correlationId().equals(estimate[4])) {
                return Uni.createFrom().failure(new IllegalArgumentException("Execution event does not match estimate"));
            }
            UUID chargeId = UUID.randomUUID();
            UUID chargeIssuedEventId = UUID.randomUUID();
            OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
            var charge = new PendingChargeCommand(chargeId, command.estimateId(), command.workOrderId(),
                    (UUID) estimate[0], (String) estimate[1], command.sagaId(), command.correlationId(),
                    amount, CURRENCY, now, command.eventId(), chargeIssuedEventId,
                    command.workOrderId().toString(), command.traceparent(), null);
            return session.createNativeQuery("""
                    INSERT INTO oficina_billing.payment_charge
                        (charge_id, estimate_id, work_order_id, customer_id, customer_email, saga_id,
                         correlation_id, execution_event_id, charge_issued_event_id, idempotency_key, amount, currency,
                         status, created_at, traceparent)
                    VALUES (:id, :estimate, :workOrder, :customer, :email, :saga, :correlation,
                            :executionEvent, :chargeIssuedEvent, :idempotencyKey, :amount, :currency,
                            'PENDING', :createdAt, :traceparent)
                    ON CONFLICT (work_order_id) DO NOTHING
                    RETURNING charge_id
                    """).setParameter("id", charge.id()).setParameter("estimate", charge.estimateId())
                    .setParameter("workOrder", charge.workOrderId()).setParameter("customer", charge.customerId())
                    .setParameter("email", charge.customerEmail()).setParameter("saga", charge.sagaId())
                    .setParameter("correlation", charge.correlationId()).setParameter("executionEvent", charge.executionEventId())
                    .setParameter("chargeIssuedEvent", charge.chargeIssuedEventId())
                    .setParameter("idempotencyKey", charge.idempotencyKey()).setParameter("amount", charge.amount())
                    .setParameter("currency", charge.currency()).setParameter("createdAt", charge.createdAt())
                    .setParameter("traceparent", charge.traceparent()).getResultList().flatMap(inserted -> {
                        if (inserted.isEmpty()) {
                            return Uni.createFrom().item(false);
                        }
                        return insertEvent("billing.charge-issued", charge, charge.chargeIssuedEventId(), session)
                                .chain(() -> session.createNativeQuery("""
                                        INSERT INTO oficina_billing.billing_charge_email_outbox
                                            (charge_id, created_at) VALUES (:id, now())
                                        ON CONFLICT (charge_id) DO NOTHING
                                        """).setParameter("id", charge.id()).executeUpdate())
                                .replaceWith(true);
                    });
        }));
    }

    @Override
    public Uni<List<PendingChargeCommand>> leasePending(int limit) {
        return Panache.getSession().flatMap(session -> session.createNativeQuery("""
                UPDATE oficina_billing.payment_charge c
                SET gateway_lease_until = now() + interval '60 seconds', gateway_attempts = gateway_attempts + 1
                WHERE c.charge_id IN (
                    SELECT charge_id FROM oficina_billing.payment_charge
                    WHERE status = 'PENDING' AND (gateway_lease_until IS NULL OR gateway_lease_until < now())
                    ORDER BY created_at LIMIT :limit FOR UPDATE SKIP LOCKED
                )
                RETURNING c.charge_id, c.estimate_id, c.work_order_id, c.customer_id, c.customer_email,
                          c.saga_id, c.correlation_id, c.amount, c.currency, c.created_at,
                          c.execution_event_id, c.charge_issued_event_id, c.idempotency_key, c.traceparent,
                          c.gateway_order_id
                """, Object[].class).setParameter("limit", limit).getResultList().map(rows -> {
            List<PendingChargeCommand> charges = new ArrayList<>();
            for (Object[] row : rows) {
                charges.add(toCharge(row));
            }
            return List.copyOf(charges);
        }));
    }

    @Override
    public Uni<Void> recordOutcome(UUID chargeId, PaymentOutcome outcome, String traceparent) {
        return Panache.getSession().flatMap(session -> session.createNativeQuery("""
                UPDATE oficina_billing.payment_charge SET status = :status,
                    confirmed_at = CASE WHEN :paid THEN now() ELSE NULL END, gateway_lease_until = NULL
                WHERE charge_id = :id AND status = 'PENDING'
                RETURNING charge_id, estimate_id, work_order_id, customer_id, customer_email, saga_id,
                          correlation_id, amount, currency, created_at, execution_event_id,
                          charge_issued_event_id, idempotency_key, traceparent, gateway_order_id
                """, Object[].class).setParameter("status",
                outcome == PaymentOutcome.APPROVED ? "PAID" : "DECLINED")
                .setParameter("paid", outcome == PaymentOutcome.APPROVED)
                .setParameter("id", chargeId).getResultList().flatMap(rows -> {
                    if (rows.isEmpty()) {
                        return Uni.createFrom().voidItem();
                    }
                    Object[] row = rows.getFirst();
                    var charge = toCharge(row, traceparent);
                    UUID eventId = UUID.randomUUID();
                    String eventType = outcome == PaymentOutcome.APPROVED ? "payment.confirmed" : "payment.declined";
                    return insertEvent(eventType, charge, eventId, session);
                }));
    }

    @Override
    public Uni<Void> registerGatewayOrder(UUID chargeId, String orderId, String qrData) {
        return Panache.getSession().flatMap(session -> session.createNativeQuery("""
                UPDATE oficina_billing.payment_charge SET gateway_order_id = :orderId, qr_data = :qrData
                WHERE charge_id = :id AND status = 'PENDING' AND gateway_order_id IS NULL
                """).setParameter("orderId", orderId).setParameter("qrData", qrData)
                .setParameter("id", chargeId).executeUpdate().replaceWithVoid());
    }

    @Override
    public Uni<Void> discardGatewayOrder(UUID chargeId, String orderId) {
        return Panache.getSession().flatMap(session -> session.createNativeQuery("""
                WITH discarded AS (
                    UPDATE oficina_billing.payment_charge
                    SET gateway_order_id = NULL, qr_data = NULL, gateway_lease_until = NULL,
                        idempotency_key = work_order_id || '-' || gen_random_uuid()
                    WHERE charge_id = :id AND status = 'PENDING' AND gateway_order_id = :orderId
                    RETURNING charge_id
                )
                UPDATE oficina_billing.billing_charge_email_outbox
                SET status = 'PENDING', attempts = 0, next_attempt_at = now(), lease_until = NULL, sent_at = NULL
                WHERE charge_id IN (SELECT charge_id FROM discarded)
                """).setParameter("id", chargeId).setParameter("orderId", orderId)
                .executeUpdate().replaceWithVoid());
    }

    @Override
    public Uni<PendingChargeCommand> findPendingByGatewayOrder(String orderId) {
        return Panache.getSession().flatMap(session -> session.createNativeQuery("""
                SELECT charge_id, estimate_id, work_order_id, customer_id, customer_email, saga_id,
                       correlation_id, amount, currency, created_at, execution_event_id,
                       charge_issued_event_id, idempotency_key, traceparent, gateway_order_id
                FROM oficina_billing.payment_charge
                WHERE gateway_order_id = :orderId AND status = 'PENDING'
                """, Object[].class).setParameter("orderId", orderId)
                .getResultList().map(rows -> rows.isEmpty() ? null : toCharge(rows.getFirst())));
    }

    @Override
    public Uni<PendingChargeCommand> findCustomerCharge(UUID workOrderId, UUID customerId) {
        return Panache.getSession().flatMap(session -> session.createNativeQuery("""
                SELECT charge_id, estimate_id, work_order_id, customer_id, customer_email, saga_id,
                       correlation_id, amount, currency, created_at, execution_event_id,
                       charge_issued_event_id, idempotency_key, traceparent, gateway_order_id
                FROM oficina_billing.payment_charge
                WHERE work_order_id = :workOrder AND customer_id = :customer
                """, Object[].class).setParameter("workOrder", workOrderId).setParameter("customer", customerId)
                .getResultList().map(rows -> rows.isEmpty() ? null : toCharge(rows.getFirst())));
    }

    private PendingChargeCommand toCharge(Object... row) {
        return toCharge(row, (String) row[13]);
    }

    private PendingChargeCommand toCharge(Object[] row, String traceparent) {
        return new PendingChargeCommand((UUID) row[0], (UUID) row[1], (UUID) row[2], (UUID) row[3],
                (String) row[4], (UUID) row[5], (UUID) row[6], (java.math.BigDecimal) row[7],
                (String) row[8], (OffsetDateTime) row[9], (UUID) row[10], (UUID) row[11],
                (String) row[12], traceparent, (String) row[14]);
    }

    private Uni<Void> insertEvent(String eventType, PendingChargeCommand charge, UUID eventId,
            org.hibernate.reactive.mutiny.Mutiny.Session session) {
        return session.createNativeQuery("""
                INSERT INTO oficina_billing.billing_event_outbox
                    (event_id, work_order_id, message_group_id, event_type, payload, traceparent, created_at)
                VALUES (:eventId, :workOrder, :groupId, :eventType,
                    CAST(CAST(:payload AS text) AS jsonb), :traceparent, now())
                """).setParameter("eventId", eventId).setParameter("workOrder", charge.workOrderId())
                .setParameter("groupId", charge.workOrderId().toString()).setParameter("eventType", eventType)
                .setParameter("payload", encoder.encode(eventType, eventId, charge))
                .setParameter("traceparent", charge.traceparent()).executeUpdate().replaceWithVoid();
    }
}
