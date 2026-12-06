package br.com.fiap.postech.soat16.billing.estimate.domain.model;

import java.time.OffsetDateTime;
import java.util.Objects;
import java.util.UUID;

/** Single-use decision capability. The raw signed token is never persisted. */
public class EstimateDecisionToken {
    private final UUID id;
    private final UUID estimateId;
    private final DecisionAction action;
    private final OffsetDateTime issuedAt;
    private final OffsetDateTime expiresAt;
    private OffsetDateTime consumedAt;

    private EstimateDecisionToken(UUID id, UUID estimateId, DecisionAction action, OffsetDateTime issuedAt,
            OffsetDateTime expiresAt, OffsetDateTime consumedAt) {
        this.id = Objects.requireNonNull(id);
        this.estimateId = Objects.requireNonNull(estimateId);
        this.action = Objects.requireNonNull(action);
        this.issuedAt = Objects.requireNonNull(issuedAt);
        this.expiresAt = Objects.requireNonNull(expiresAt);
        this.consumedAt = consumedAt;
    }

    public static EstimateDecisionToken issue(UUID id, UUID estimateId, DecisionAction action,
            OffsetDateTime issuedAt, OffsetDateTime expiresAt) {
        return new EstimateDecisionToken(id, estimateId, action, issuedAt, expiresAt, null);
    }

    public static EstimateDecisionToken restore(UUID id, UUID estimateId, DecisionAction action,
            OffsetDateTime issuedAt, OffsetDateTime expiresAt, OffsetDateTime consumedAt) {
        return new EstimateDecisionToken(id, estimateId, action, issuedAt, expiresAt, consumedAt);
    }

    public void consume(OffsetDateTime now) {
        if (consumedAt != null) {
            throw new IllegalStateException("Decision token already used");
        }
        if (!now.isBefore(expiresAt)) {
            throw new IllegalArgumentException("Decision token expired");
        }
        consumedAt = now;
    }

    public UUID getId() { return id; }
    public UUID getEstimateId() { return estimateId; }
    public DecisionAction getAction() { return action; }
    public OffsetDateTime getIssuedAt() { return issuedAt; }
    public OffsetDateTime getExpiresAt() { return expiresAt; }
    public OffsetDateTime getConsumedAt() { return consumedAt; }
}
