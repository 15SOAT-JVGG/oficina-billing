package br.com.fiap.postech.soat16.billing.estimate.domain.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.time.OffsetDateTime;
import java.util.UUID;

import org.junit.jupiter.api.Test;

class EstimateDecisionTokenTest {
    @Test
    void issueAndConsumeOnceBeforeExpiry() {
        OffsetDateTime issued = OffsetDateTime.now();
        OffsetDateTime expiry = issued.plusDays(7);
        EstimateDecisionToken token = EstimateDecisionToken.issue(UUID.randomUUID(), UUID.randomUUID(),
                DecisionAction.APPROVE, issued, expiry);
        assertNull(token.getConsumedAt());
        assertEquals(DecisionAction.APPROVE, token.getAction());
        assertEquals(issued, token.getIssuedAt());
        assertEquals(expiry, token.getExpiresAt());
        OffsetDateTime consumed = issued.plusDays(1);
        token.consume(consumed);
        assertEquals(consumed, token.getConsumedAt());
        assertThrows(IllegalStateException.class, () -> token.consume(issued.plusDays(2)));
    }

    @Test
    void expiredAndRestoredConsumedTokensCannotBeUsed() {
        OffsetDateTime issued = OffsetDateTime.now();
        OffsetDateTime expiry = issued.plusDays(7);
        var expired = EstimateDecisionToken.issue(UUID.randomUUID(), UUID.randomUUID(), DecisionAction.REJECT,
                issued, expiry);
        assertThrows(IllegalArgumentException.class, () -> expired.consume(expiry));

        var restored = EstimateDecisionToken.restore(UUID.randomUUID(), UUID.randomUUID(), DecisionAction.REJECT,
                issued, expiry, issued.plusDays(1));
        assertEquals(DecisionAction.REJECT, restored.getAction());
        assertEquals(issued.plusDays(1), restored.getConsumedAt());
        assertThrows(IllegalStateException.class, () -> restored.consume(issued.plusDays(2)));
    }
}
