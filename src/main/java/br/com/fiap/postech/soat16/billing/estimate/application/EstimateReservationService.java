package br.com.fiap.postech.soat16.billing.estimate.application;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;

import jakarta.enterprise.context.ApplicationScoped;

import br.com.fiap.postech.soat16.billing.estimate.application.command.ProcessReservationResultCommand;
import br.com.fiap.postech.soat16.billing.estimate.application.port.out.EstimateReservationPersistencePort;
import br.com.fiap.postech.soat16.billing.estimate.application.port.out.EventInboxPort;
import br.com.fiap.postech.soat16.billing.estimate.application.port.out.EventOutboxPort;

import io.quarkus.hibernate.reactive.panache.common.WithTransaction;
import io.smallrye.mutiny.Uni;
import lombok.RequiredArgsConstructor;

@ApplicationScoped
@RequiredArgsConstructor
public class EstimateReservationService {
    private final EventInboxPort inbox;
    private final EstimateReservationPersistencePort estimates;
    private final EventOutboxPort outbox;

    @WithTransaction
    public Uni<Void> process(ProcessReservationResultCommand command) {
        return inbox.claim(command.eventId(), command.workOrderId(), command.eventType()).flatMap(claimed -> {
            if (!claimed) {
                return Uni.createFrom().voidItem();
            }
            if ("parts.reserved".equals(command.eventType())) {
                OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
                return estimates.queueDecisionNotification(command.estimateId(), command.workOrderId(), command.eventId(),
                        UUID.randomUUID(), UUID.randomUUID(), now, now.plusDays(7), command.traceparent())
                        .replaceWithVoid();
            }
            return estimates.cancel(command.estimateId(), command.workOrderId()).flatMap(changed -> {
                if (changed == 0) {
                    return Uni.createFrom().failure(
                            new IllegalStateException("Estimate not found or no longer pending reservation"));
                }
                return outbox.recordCancelled(command.estimateId(), command.workOrderId(), command.sagaId(),
                        command.correlationId(), command.eventId(), command.code(), command.message(),
                        command.traceparent());
            });
        });
    }
}
