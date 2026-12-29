package br.com.fiap.postech.soat16.billing.estimate.adapter.out.messaging;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;

import jakarta.enterprise.context.ApplicationScoped;

import org.eclipse.microprofile.config.inject.ConfigProperty;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

import br.com.fiap.postech.soat16.billing.estimate.adapter.out.security.DecisionTokenSignerAdapter;

import io.quarkus.hibernate.reactive.panache.Panache;
import io.quarkus.logging.Log;
import io.quarkus.mailer.Mail;
import io.quarkus.mailer.reactive.ReactiveMailer;
import io.quarkus.scheduler.Scheduled;
import io.smallrye.mutiny.Uni;
import lombok.RequiredArgsConstructor;

@ApplicationScoped
@RequiredArgsConstructor
public class EstimateNotificationWorker {
    private final ReactiveMailer mailer;
    private final DecisionTokenSignerAdapter signer;
    private final ObjectMapper mapper;
    @ConfigProperty(name = "app.estimate.decision-base-url") String baseUrl;

    @Scheduled(every = "5s", concurrentExecution = Scheduled.ConcurrentExecution.SKIP)
    Uni<Void> run() {
        return processNext();
    }

    public Uni<Void> processNext() {
        return claim().flatMap(job -> job == null ? Uni.createFrom().voidItem() : send(job)
                .chain(() -> complete(job)).onFailure().invoke(error -> Log.warnf(
                        "SMTP delivery failed for estimate %s (%s); retry scheduled",
                        job.estimateId, error.getClass().getSimpleName()))
                .onFailure().recoverWithUni(error -> retry(job)));
    }

    private Uni<Job> claim() {
        return Panache.withTransaction(() -> Panache.getSession().flatMap(session -> session.createNativeQuery("""
                SELECT e.estimate_id, e.work_order_id, e.customer_email, e.saga_id, e.correlation_id,
                       e.reservation_event_id, e.decision_expires_at, a.token_id, r.token_id, q.traceparent
                FROM oficina_billing.billing_email_outbox q
                JOIN oficina_billing.estimate e ON e.estimate_id = q.estimate_id
                JOIN oficina_billing.estimate_decision_token a ON a.estimate_id=e.estimate_id AND a.action='APPROVE'
                JOIN oficina_billing.estimate_decision_token r ON r.estimate_id=e.estimate_id AND r.action='REJECT'
                WHERE (q.status='PENDING' AND q.next_attempt_at <= now())
                   OR (q.status='PROCESSING' AND q.lease_until < now())
                ORDER BY q.created_at LIMIT 1 FOR UPDATE OF q SKIP LOCKED
                """, Object[].class).getResultList().flatMap(rows -> {
            if (rows.isEmpty()) {
                return Uni.createFrom().nullItem();
            }
            Object[] row = rows.getFirst();
            return session.createNativeQuery("""
                    UPDATE oficina_billing.billing_email_outbox
                    SET status='PROCESSING', attempts=attempts+1, lease_until=now()+interval '2 minutes'
                    WHERE estimate_id=:id
                    """).setParameter("id", row[0]).executeUpdate().replaceWith(new Job(row));
        })));
    }

    private Uni<Void> send(Job j) {
        String approve = signer.issue(j.approveToken, "APPROVE");
        String reject = signer.issue(j.rejectToken, "REJECT");
        String text = "Seu orçamento está disponível. Aprovar: " + baseUrl + "/" + approve
                + "\nRecusar: " + baseUrl + "/" + reject;
        return mailer.send(Mail.withText(j.email, "Orçamento da ordem de serviço", text));
    }

    private Uni<Void> complete(Job j) {
        UUID eventId = UUID.randomUUID();
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        try {
            var event = mapper.createObjectNode().put("eventId", eventId.toString())
                    .put("type", "estimate.sent-to-customer").put("version", 1)
                    .put("sagaId", j.sagaId.toString()).put("correlationId", j.correlationId.toString())
                    .put("causationId", j.reservationEventId.toString()).put("workOrderId", j.workOrderId.toString())
                    .put("occurredAt", now.toString());
            event.putObject("data").put("estimateId", j.estimateId.toString())
                    .put("decisionExpiresAt", j.expires.toString());
            String payload = mapper.writeValueAsString(event);
            return Panache.withTransaction(() -> Panache.getSession().flatMap(session -> session.createNativeQuery("""
                    UPDATE oficina_billing.estimate SET status='WAITING_APPROVAL', sent_event_id=:event
                    WHERE estimate_id=:id AND status='PENDING_NOTIFICATION'
                    """).setParameter("event", eventId).setParameter("id", j.estimateId).executeUpdate()
                    .flatMap(changed -> changed == 0 ? Uni.createFrom().voidItem() : session.createNativeQuery("""
                    INSERT INTO oficina_billing.billing_event_outbox
                      (event_id, work_order_id, event_type, payload, traceparent, created_at)
                    VALUES (:event, :work, 'estimate.sent-to-customer', CAST(CAST(:payload AS text) AS jsonb), :trace, now())
                    """).setParameter("event", eventId).setParameter("work", j.workOrderId)
                    .setParameter("payload", payload).setParameter("trace", j.traceparent)
                    .executeUpdate().flatMap(ignored -> session.createNativeQuery("""
                    UPDATE oficina_billing.billing_email_outbox SET status='SENT', sent_at=now(), lease_until=NULL
                    WHERE estimate_id=:id
                    """).setParameter("id", j.estimateId).executeUpdate().replaceWithVoid()))));
        } catch (JsonProcessingException exception) {
            return Uni.createFrom().failure(exception);
        }
    }

    private Uni<Void> retry(Job j) {
        return Panache.withTransaction(() -> Panache.getSession().flatMap(session -> session.createNativeQuery("""
                UPDATE oficina_billing.billing_email_outbox
                SET status='PENDING', lease_until=NULL,
                    next_attempt_at=now() + make_interval(secs => LEAST(3600, 5 * power(2, LEAST(attempts, 9))::int)),
                    last_error='SMTP delivery failed'
                WHERE estimate_id=:id AND status <> 'SENT'
                """).setParameter("id", j.estimateId).executeUpdate().replaceWithVoid()));
    }

    private static final class Job {
        final UUID estimateId;
        final UUID workOrderId;
        final UUID sagaId;
        final UUID correlationId;
        final UUID reservationEventId;
        final UUID approveToken;
        final UUID rejectToken;
        final String email;
        final String traceparent;
        final OffsetDateTime expires;
        Job(Object... r) {
            estimateId = (UUID) r[0];
            workOrderId = (UUID) r[1];
            email = (String) r[2];
            sagaId = (UUID) r[3];
            correlationId = (UUID) r[4];
            reservationEventId = (UUID) r[5];
            expires = (OffsetDateTime) r[6];
            approveToken = (UUID) r[7];
            rejectToken = (UUID) r[8];
            traceparent = (String) r[9];
        }
    }
}
