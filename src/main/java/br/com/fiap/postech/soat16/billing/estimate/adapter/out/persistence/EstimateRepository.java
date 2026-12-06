package br.com.fiap.postech.soat16.billing.estimate.adapter.out.persistence;

import java.time.OffsetDateTime;
import java.util.UUID;

import jakarta.enterprise.context.ApplicationScoped;

import br.com.fiap.postech.soat16.billing.estimate.adapter.out.persistence.entity.EstimateJpaEntity;
import br.com.fiap.postech.soat16.billing.estimate.adapter.out.persistence.mapper.EstimatePersistenceMapper;
import br.com.fiap.postech.soat16.billing.estimate.application.port.out.EstimatePersistencePort;
import br.com.fiap.postech.soat16.billing.estimate.application.port.out.EstimateReservationPersistencePort;
import br.com.fiap.postech.soat16.billing.estimate.domain.model.Estimate;

import io.quarkus.hibernate.reactive.panache.PanacheRepositoryBase;
import io.smallrye.mutiny.Uni;

@ApplicationScoped
public class EstimateRepository implements PanacheRepositoryBase<EstimateJpaEntity, UUID>, EstimatePersistencePort,
        EstimateReservationPersistencePort {

    @Override
    public Uni<Integer> cancel(UUID estimateId, UUID workOrderId) {
        return update("status = 'CANCELLED' where id = ?1 and workOrderId = ?2 and status = 'PENDING_RESERVATION'",
                estimateId, workOrderId);
    }

    @Override
    public Uni<Integer> markWaitingApproval(UUID estimateId, UUID workOrderId) {
        return update("status = 'WAITING_APPROVAL' where id = ?1 and workOrderId = ?2 and status = 'PENDING_RESERVATION'",
                estimateId, workOrderId);
    }

    @Override
    public Uni<Integer> queueDecisionNotification(UUID estimateId, UUID workOrderId, UUID reservationEventId,
            UUID approveTokenId, UUID rejectTokenId, OffsetDateTime issuedAt, OffsetDateTime expiresAt,
            String traceparent) {
        return update("status = 'PENDING_NOTIFICATION', reservationEventId = ?3, decisionExpiresAt = ?4 "
                + "where id = ?1 and workOrderId = ?2 and status = 'PENDING_RESERVATION'",
                estimateId, workOrderId, reservationEventId, expiresAt).flatMap(changed -> {
            if (changed == 0) {
                return Uni.createFrom().item(0);
            }
            return getSession().flatMap(session -> session.createNativeQuery("""
                    INSERT INTO oficina_billing.estimate_decision_token
                        (token_id, estimate_id, action, issued_at, expires_at)
                    VALUES (:approve, :estimate, 'APPROVE', :issued, :expires),
                           (:reject, :estimate, 'REJECT', :issued, :expires)
                    ON CONFLICT (estimate_id, action) DO NOTHING
                    """).setParameter("approve", approveTokenId).setParameter("reject", rejectTokenId)
                    .setParameter("estimate", estimateId).setParameter("issued", issuedAt)
                    .setParameter("expires", expiresAt).executeUpdate().flatMap(ignored -> session
                    .createNativeQuery("""
                            INSERT INTO oficina_billing.billing_email_outbox
                                (estimate_id, status, traceparent, created_at)
                            VALUES (:estimate, 'PENDING', :traceparent, now()) ON CONFLICT (estimate_id) DO NOTHING
                            """).setParameter("estimate", estimateId).setParameter("traceparent", traceparent)
                    .executeUpdate()).replaceWith(changed));
        });
    }

    @Override
    public Uni<Void> save(Estimate estimate) {
        return persist(EstimatePersistenceMapper.toJpaEntity(estimate)).replaceWithVoid();
    }
}
