package br.com.fiap.postech.soat16.billing.estimate.domain.model;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/** Orçamento da OS com snapshot dos preços do catálogo pertencente ao Billing. */
public class Estimate {

    private final UUID id;
    private final UUID workOrderId;
    private final UUID customerId;
    private final String customerEmail;
    private final UUID openingEventId;
    private final UUID sagaId;
    private final UUID correlationId;
    private final List<EstimateItem> items;
    private final BigDecimal totalAmount;
    private final OffsetDateTime createdAt;
    private EstimateStatus status;
    private UUID reservationEventId;
    private UUID sentEventId;
    private OffsetDateTime decisionExpiresAt;
    private OffsetDateTime decidedAt;
    private EstimateDecision decision;

    private Estimate(UUID id, UUID workOrderId, UUID customerId, String customerEmail, UUID openingEventId,
            UUID sagaId, UUID correlationId, List<EstimateItem> items, BigDecimal totalAmount,
            OffsetDateTime createdAt, EstimateStatus status, UUID reservationEventId, UUID sentEventId,
            OffsetDateTime decisionExpiresAt, OffsetDateTime decidedAt, EstimateDecision decision) {
        this.id = id;
        this.workOrderId = workOrderId;
        this.customerId = customerId;
        this.customerEmail = customerEmail;
        this.openingEventId = openingEventId;
        this.sagaId = sagaId;
        this.correlationId = correlationId;
        this.items = items;
        this.totalAmount = totalAmount;
        this.createdAt = createdAt;
        this.status = status;
        this.reservationEventId = reservationEventId;
        this.sentEventId = sentEventId;
        this.decisionExpiresAt = decisionExpiresAt;
        this.decidedAt = decidedAt;
        this.decision = decision;
    }

    public static Estimate create(UUID id, UUID workOrderId, UUID customerId, String customerEmail,
            UUID openingEventId, UUID sagaId,
            UUID correlationId, List<EstimateItem> items, OffsetDateTime createdAt) {
        Objects.requireNonNull(id);
        Objects.requireNonNull(workOrderId);
        Objects.requireNonNull(customerId);
        if (customerEmail == null || customerEmail.isBlank()) {
            throw new IllegalArgumentException("Customer email is required");
        }
        Objects.requireNonNull(openingEventId);
        Objects.requireNonNull(sagaId);
        Objects.requireNonNull(correlationId);
        Objects.requireNonNull(createdAt);
        var snapshot = List.copyOf(items);
        if (snapshot.isEmpty()) {
            throw new IllegalArgumentException("An estimate requires at least one requested item");
        }
        var totalAmount = snapshot.stream().map(EstimateItem::totalPrice).reduce(BigDecimal.ZERO, BigDecimal::add);
        return new Estimate(id, workOrderId, customerId, customerEmail, openingEventId, sagaId, correlationId,
                snapshot, totalAmount, createdAt, EstimateStatus.PENDING_RESERVATION, null, null, null, null, null);
    }

    public static Estimate restore(UUID id, UUID workOrderId, UUID customerId, String customerEmail,
            UUID openingEventId, UUID sagaId, UUID correlationId, List<EstimateItem> items,
            BigDecimal totalAmount, OffsetDateTime createdAt, EstimateStatus status, UUID reservationEventId,
            UUID sentEventId, OffsetDateTime decisionExpiresAt, OffsetDateTime decidedAt, EstimateDecision decision) {
        return new Estimate(id, workOrderId, customerId, customerEmail, openingEventId, sagaId, correlationId,
                List.copyOf(items), totalAmount, createdAt, status, reservationEventId, sentEventId,
                decisionExpiresAt, decidedAt, decision);
    }

    public void scheduleDecisionNotification(UUID causationEventId, OffsetDateTime expiresAt) {
        if (status != EstimateStatus.PENDING_RESERVATION) {
            throw new IllegalStateException("Estimate is not awaiting a parts reservation");
        }
        Objects.requireNonNull(causationEventId);
        Objects.requireNonNull(expiresAt);
        reservationEventId = causationEventId;
        decisionExpiresAt = expiresAt;
        status = EstimateStatus.PENDING_NOTIFICATION;
    }

    public void markSentToCustomer(UUID eventId) {
        if (status != EstimateStatus.PENDING_NOTIFICATION) {
            throw new IllegalStateException("Estimate is not awaiting notification");
        }
        sentEventId = Objects.requireNonNull(eventId);
        status = EstimateStatus.WAITING_APPROVAL;
    }

    public void approve(OffsetDateTime occurredAt) {
        decide(EstimateDecision.APPROVED, occurredAt);
    }

    public void reject(OffsetDateTime occurredAt) {
        decide(EstimateDecision.REJECTED, occurredAt);
    }

    private void decide(EstimateDecision value, OffsetDateTime occurredAt) {
        if (status != EstimateStatus.WAITING_APPROVAL) {
            throw new IllegalStateException("Estimate is not awaiting a customer decision");
        }
        decision = value;
        decidedAt = Objects.requireNonNull(occurredAt);
        status = value == EstimateDecision.APPROVED ? EstimateStatus.APPROVED : EstimateStatus.REJECTED;
    }

    public UUID getId() { return id; }
    public UUID getWorkOrderId() { return workOrderId; }
    public UUID getCustomerId() { return customerId; }
    public String getCustomerEmail() { return customerEmail; }
    public UUID getOpeningEventId() { return openingEventId; }
    public UUID getSagaId() { return sagaId; }
    public UUID getCorrelationId() { return correlationId; }
    public List<EstimateItem> getItems() { return List.copyOf(items); }
    public BigDecimal getTotalAmount() { return totalAmount; }
    public OffsetDateTime getCreatedAt() { return createdAt; }
    public EstimateStatus getStatus() { return status; }
    public UUID getReservationEventId() { return reservationEventId; }
    public UUID getSentEventId() { return sentEventId; }
    public OffsetDateTime getDecisionExpiresAt() { return decisionExpiresAt; }
    public OffsetDateTime getDecidedAt() { return decidedAt; }
    public EstimateDecision getDecision() { return decision; }
}
