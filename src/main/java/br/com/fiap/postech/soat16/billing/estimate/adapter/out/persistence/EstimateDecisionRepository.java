package br.com.fiap.postech.soat16.billing.estimate.adapter.out.persistence;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;

import jakarta.enterprise.context.ApplicationScoped;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

import br.com.fiap.postech.soat16.billing.estimate.application.port.out.EstimateDecisionPersistencePort;
import br.com.fiap.postech.soat16.billing.shared.adapter.EventTracing;

import io.opentelemetry.api.trace.Span;
import io.quarkus.hibernate.reactive.panache.Panache;
import io.quarkus.hibernate.reactive.panache.common.WithTransaction;
import io.smallrye.mutiny.Uni;
import lombok.RequiredArgsConstructor;

@ApplicationScoped
@RequiredArgsConstructor
public class EstimateDecisionRepository implements EstimateDecisionPersistencePort {
    private final ObjectMapper mapper;
    private final Clock clock;

    @Override
    @WithTransaction
    public Uni<Integer> decideByToken(UUID tokenId, String action) {
        return Panache.getSession().flatMap(session -> session.createNativeQuery("""
                SELECT e.estimate_id, e.work_order_id, e.saga_id, e.correlation_id, e.sent_event_id,
                       t.action, t.expires_at, t.consumed_at, e.status, e.decision_expires_at
                FROM oficina_billing.estimate_decision_token t
                JOIN oficina_billing.estimate e ON e.estimate_id=t.estimate_id
                WHERE t.token_id=:token FOR UPDATE OF t, e
                """, Object[].class).setParameter("token", tokenId).getResultList().flatMap(rows -> {
            if (rows.isEmpty() || !action.equals(rows.getFirst()[5])) {
                return Uni.createFrom().item(400);
            }
            Object[] row = rows.getFirst();
            if (row[7] != null || expired(row[6]) || expired(row[9])) {
                return Uni.createFrom().item(410);
            }
            if (!"WAITING_APPROVAL".equals(row[8])) {
                return Uni.createFrom().item(409);
            }
            return saveDecision(session, row, action, tokenId);
        }));
    }

    @Override
    @WithTransaction
    public Uni<Integer> decide(UUID workOrderId, UUID estimateId, String action, UUID customerId) {
        String normalized = action.toUpperCase(java.util.Locale.ROOT);
        return Panache.getSession().flatMap(session -> session.createNativeQuery("""
                SELECT estimate_id, work_order_id, saga_id, correlation_id, sent_event_id,
                       decision_expires_at, status
                FROM oficina_billing.estimate WHERE estimate_id=:estimate AND work_order_id=:work
                  AND (CAST(:customer AS uuid) IS NULL OR customer_id=CAST(:customer AS uuid)) FOR UPDATE
                """, Object[].class).setParameter("estimate", estimateId).setParameter("work", workOrderId)
                .setParameter("customer", customerId).getResultList().flatMap(rows -> {
                    if (rows.isEmpty()) {
                        return Uni.createFrom().item(404);
                    }
                    Object[] row = rows.getFirst();
                    if (expired(row[5])) {
                        return Uni.createFrom().item(410);
                    }
                    if (!"WAITING_APPROVAL".equals(row[6])) {
                        return Uni.createFrom().item(409);
                    }
                    return saveDecision(session, row, normalized, null);
                }));
    }

    private boolean expired(Object value) {
        return value instanceof OffsetDateTime expiresAt && !expiresAt.toInstant().isAfter(clock.instant());
    }

    private Uni<Integer> saveDecision(org.hibernate.reactive.mutiny.Mutiny.Session session, Object[] row,
            String action, UUID consumedTokenId) {
        UUID eventId = UUID.randomUUID();
        UUID estimateId = (UUID) row[0];
        UUID workOrderId = (UUID) row[1];
        String status = "APPROVE".equals(action) ? "APPROVED" : "REJECTED";
        String type = "APPROVE".equals(action) ? "estimate.approved" : "estimate.rejected";
        var payload = mapper.createObjectNode().put("eventId", eventId.toString()).put("type", type)
                .put("version", 1).put("sagaId", row[2].toString()).put("correlationId", row[3].toString())
                .put("causationId", row[4].toString()).put("workOrderId", workOrderId.toString())
                .put("occurredAt", OffsetDateTime.ofInstant(clock.instant(), ZoneOffset.UTC).toString());
        payload.putObject("data").put("estimateId", estimateId.toString()).put("reservationId", estimateId.toString());
        try {
            String json = mapper.writeValueAsString(payload);
            return session.createNativeQuery("""
                    UPDATE oficina_billing.estimate SET status=:status, decision=:status, decided_at=now()
                    WHERE estimate_id=:id AND status='WAITING_APPROVAL'
                    """).setParameter("status", status).setParameter("id", estimateId).executeUpdate()
                    .flatMap(changed -> changed == 0 ? Uni.createFrom().item(409) :
                            persistDecisionAndEvent(session, eventId, workOrderId, estimateId, type, json, consumedTokenId));
        } catch (JsonProcessingException exception) { return Uni.createFrom().failure(exception); }
    }

    private Uni<Integer> persistDecisionAndEvent(org.hibernate.reactive.mutiny.Mutiny.Session session,
            UUID eventId, UUID workOrderId, UUID estimateId, String type, String json, UUID tokenId) {
        Uni<Integer> consumed = tokenId == null ? Uni.createFrom().item(0)
                : session.createNativeQuery("UPDATE oficina_billing.estimate_decision_token SET consumed_at=now() "
                        + "WHERE token_id=:token AND consumed_at IS NULL")
                        .setParameter("token", tokenId).executeUpdate();
        return consumed.flatMap(ignored -> session.createNativeQuery("""
                INSERT INTO oficina_billing.billing_event_outbox
                  (event_id, work_order_id, event_type, payload, traceparent, created_at)
                VALUES (:event, :work, :type, CAST(CAST(:payload AS text) AS jsonb), :traceparent, now())
                """).setParameter("event", eventId).setParameter("work", workOrderId)
                .setParameter("type", type).setParameter("payload", json)
                .setParameter("traceparent", EventTracing.traceparent(Span.current(), null))
                .executeUpdate().replaceWith(204));
    }
}
