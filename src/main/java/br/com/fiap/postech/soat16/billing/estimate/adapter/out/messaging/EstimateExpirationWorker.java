package br.com.fiap.postech.soat16.billing.estimate.adapter.out.messaging;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;

import jakarta.enterprise.context.ApplicationScoped;

import io.quarkus.hibernate.reactive.panache.Panache;
import io.quarkus.scheduler.Scheduled;
import io.smallrye.mutiny.Uni;
import lombok.RequiredArgsConstructor;

@ApplicationScoped
@RequiredArgsConstructor
public class EstimateExpirationWorker {
    private final Clock clock;

    @Scheduled(every = "5s", concurrentExecution = Scheduled.ConcurrentExecution.SKIP)
    Uni<Void> run() {
        return processNext();
    }

    public Uni<Void> processNext() {
        OffsetDateTime now = OffsetDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);
        return Panache.withTransaction(() -> Panache.getSession().flatMap(session -> session.createNativeQuery("""
                SELECT estimate_id, work_order_id, saga_id, correlation_id, sent_event_id
                FROM oficina_billing.estimate
                WHERE status='WAITING_APPROVAL' AND decision_expires_at <= :now
                ORDER BY decision_expires_at, estimate_id
                LIMIT 100 FOR UPDATE SKIP LOCKED
                """, Object[].class).setParameter("now", now).getResultList().flatMap(rows -> {
            Uni<Void> expirations = Uni.createFrom().voidItem();
            for (Object[] row : rows) {
                expirations = expirations.chain(() -> expire(session, row, now));
            }
            return expirations;
        })));
    }

    private Uni<Void> expire(org.hibernate.reactive.mutiny.Mutiny.Session session, Object[] row,
            OffsetDateTime now) {
        UUID eventId = UUID.randomUUID();
        UUID estimateId = (UUID) row[0];
        UUID workOrderId = (UUID) row[1];
        return session.createNativeQuery("""
                    UPDATE oficina_billing.estimate SET status='EXPIRED'
                    WHERE estimate_id=:id AND status='WAITING_APPROVAL' AND decision_expires_at <= :now
                    """).setParameter("id", estimateId).setParameter("now", now).executeUpdate()
                .flatMap(changed -> changed == 0 ? Uni.createFrom().voidItem()
                        : session.createNativeQuery("""
                            INSERT INTO oficina_billing.billing_event_outbox
                              (event_id, work_order_id, event_type, payload, created_at)
                            VALUES (CAST(:event AS uuid), CAST(:work AS uuid), 'estimate.expired',
                              jsonb_build_object(
                                'eventId', CAST(:event AS uuid), 'type', 'estimate.expired', 'version', 1,
                                'sagaId', CAST(:saga AS uuid), 'correlationId', CAST(:correlation AS uuid),
                                'causationId', CAST(:causation AS uuid),
                                'workOrderId', CAST(:work AS uuid), 'occurredAt', CAST(:occurredAt AS text),
                                'data', jsonb_build_object('estimateId', CAST(:estimate AS uuid))), :now)
                            """).setParameter("event", eventId.toString()).setParameter("work", workOrderId.toString())
                        .setParameter("saga", row[2].toString()).setParameter("correlation", row[3].toString())
                        .setParameter("causation", row[4].toString()).setParameter("occurredAt", now.toString())
                        .setParameter("estimate", estimateId.toString()).setParameter("now", now)
                        .executeUpdate().replaceWithVoid());
    }
}
