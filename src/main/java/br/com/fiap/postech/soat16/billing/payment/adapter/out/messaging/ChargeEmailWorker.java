package br.com.fiap.postech.soat16.billing.payment.adapter.out.messaging;

import java.math.BigDecimal;
import java.util.UUID;

import jakarta.enterprise.context.ApplicationScoped;

import io.quarkus.hibernate.reactive.panache.Panache;
import io.quarkus.logging.Log;
import io.quarkus.mailer.reactive.ReactiveMailer;
import io.quarkus.scheduler.Scheduled;
import io.smallrye.mutiny.Uni;
import lombok.RequiredArgsConstructor;

@ApplicationScoped
@RequiredArgsConstructor
public class ChargeEmailWorker {
    private final ReactiveMailer mailer;

    @Scheduled(every = "5s", concurrentExecution = Scheduled.ConcurrentExecution.SKIP)
    Uni<Void> run() {
        return processNext();
    }

    public Uni<Void> processNext() {
        return claim().flatMap(job -> job == null ? Uni.createFrom().voidItem() :
                mailer.send(ChargeEmail.compose(job.email, job.amount, job.chargeId, job.qrData))
                        .chain(() -> complete(job)).onFailure().invoke(error -> Log.warnf(
                                "Charge email delivery failed for charge %s; retry scheduled", job.chargeId))
                        .onFailure().recoverWithUni(error -> retry(job)));
    }

    Uni<Job> claim() {
        return Panache.withTransaction(() -> Panache.getSession().flatMap(session -> session.createNativeQuery("""
                SELECT q.charge_id, c.customer_email, c.amount, c.qr_data
                FROM oficina_billing.billing_charge_email_outbox q
                JOIN oficina_billing.payment_charge c ON c.charge_id=q.charge_id
                WHERE c.qr_data IS NOT NULL
                  AND ((q.status='PENDING' AND q.next_attempt_at <= now())
                   OR (q.status='PROCESSING' AND q.lease_until < now()))
                ORDER BY q.created_at LIMIT 1 FOR UPDATE OF q SKIP LOCKED
                """, Object[].class).getResultList().flatMap(rows -> {
            if (rows.isEmpty()) {
                return Uni.createFrom().nullItem();
            }
            Object[] row = rows.getFirst();
            return session.createNativeQuery("""
                    UPDATE oficina_billing.billing_charge_email_outbox
                    SET status='PROCESSING', attempts=attempts+1, lease_until=now()+interval '2 minutes'
                    WHERE charge_id=:id
                    """).setParameter("id", row[0]).executeUpdate()
                    .replaceWith(new Job((UUID) row[0], (String) row[1], (BigDecimal) row[2],
                            (String) row[3]));
        })));
    }

    // Se a order foi reemitida durante o envio, o e-mail do QR novo continua pendente.
    Uni<Void> complete(Job job) {
        return Panache.withTransaction(() -> Panache.getSession().flatMap(session -> session.createNativeQuery("""
                UPDATE oficina_billing.billing_charge_email_outbox
                SET status='SENT', sent_at=now(), lease_until=NULL
                WHERE charge_id=:id AND EXISTS (SELECT 1 FROM oficina_billing.payment_charge c
                    WHERE c.charge_id=:id AND c.qr_data=:qrData)
                """).setParameter("id", job.chargeId).setParameter("qrData", job.qrData).executeUpdate().replaceWithVoid()));
    }

    private Uni<Void> retry(Job job) {
        return Panache.withTransaction(() -> Panache.getSession().flatMap(session -> session.createNativeQuery("""
                UPDATE oficina_billing.billing_charge_email_outbox
                SET status='PENDING', lease_until=NULL,
                    next_attempt_at=now() + make_interval(secs => LEAST(3600, 5 * power(2, LEAST(attempts, 9))::int)),
                    last_error='SMTP delivery failed'
                WHERE charge_id=:id AND status <> 'SENT' AND EXISTS (SELECT 1 FROM oficina_billing.payment_charge c
                    WHERE c.charge_id=:id AND c.qr_data=:qrData)
                """).setParameter("id", job.chargeId).setParameter("qrData", job.qrData).executeUpdate().replaceWithVoid()));
    }

    record Job(UUID chargeId, String email, BigDecimal amount, String qrData) { }
}
