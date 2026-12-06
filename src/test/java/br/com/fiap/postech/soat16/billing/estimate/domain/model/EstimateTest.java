package br.com.fiap.postech.soat16.billing.estimate.domain.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("Estimate — orçamento com snapshot de catálogo")
class EstimateTest {

    @Test
    @DisplayName("soma os itens e mantém uma cópia imutável da lista")
    void calculatesTotalFromItems() {
        var items = List.of(
                new EstimateItem(UUID.randomUUID(), EstimateItemType.SERVICE, "Inspeção", 1, new BigDecimal("90.00")),
                new EstimateItem(UUID.randomUUID(), EstimateItemType.PART, "Filtro", 2, new BigDecimal("15.25")));
        var estimate = create(items);

        assertEquals(new BigDecimal("120.50"), estimate.getTotalAmount());
        assertThrows(UnsupportedOperationException.class, () -> estimate.getItems().clear());
    }

    @Test
    @DisplayName("não cria orçamento vazio")
    void rejectsEmptyEstimate() {
        assertThrows(IllegalArgumentException.class, () -> create(List.of()));
    }

    @Test
    @DisplayName("reserva cria notificação e aguarda envio do e-mail antes da decisão")
    void advancesThroughNotificationBeforeDecision() {
        var estimate = create(List.of(item()));
        UUID reservationEvent = UUID.randomUUID();
        UUID sentEvent = UUID.randomUUID();
        OffsetDateTime expiry = OffsetDateTime.now().plusDays(7);

        estimate.scheduleDecisionNotification(reservationEvent, expiry);
        assertEquals(EstimateStatus.PENDING_NOTIFICATION, estimate.getStatus());
        assertEquals(reservationEvent, estimate.getReservationEventId());
        assertEquals(expiry, estimate.getDecisionExpiresAt());
        assertThrows(IllegalStateException.class, () -> estimate.scheduleDecisionNotification(UUID.randomUUID(), expiry));

        estimate.markSentToCustomer(sentEvent);
        assertEquals(EstimateStatus.WAITING_APPROVAL, estimate.getStatus());
        assertEquals(sentEvent, estimate.getSentEventId());
        assertThrows(IllegalStateException.class, () -> estimate.markSentToCustomer(UUID.randomUUID()));

        OffsetDateTime decidedAt = OffsetDateTime.now();
        estimate.approve(decidedAt);
        assertEquals(EstimateStatus.APPROVED, estimate.getStatus());
        assertEquals(EstimateDecision.APPROVED, estimate.getDecision());
        assertEquals(decidedAt, estimate.getDecidedAt());
        assertThrows(IllegalStateException.class, () -> estimate.reject(OffsetDateTime.now()));
    }

    @Test
    @DisplayName("permite rejeitar após envio e reidrata estado sem alteração")
    void rejectsAndRestoresState() {
        Estimate estimate = create(List.of(item()));
        OffsetDateTime expiry = OffsetDateTime.now().plusDays(7);
        OffsetDateTime decidedAt = OffsetDateTime.now();
        UUID reservation = UUID.randomUUID();
        UUID sent = UUID.randomUUID();
        estimate.scheduleDecisionNotification(reservation, expiry);
        estimate.markSentToCustomer(sent);
        estimate.reject(decidedAt);

        Estimate restored = Estimate.restore(estimate.getId(), estimate.getWorkOrderId(), estimate.getCustomerId(),
                estimate.getCustomerEmail(), estimate.getOpeningEventId(), estimate.getSagaId(),
                estimate.getCorrelationId(), estimate.getItems(), estimate.getTotalAmount(), estimate.getCreatedAt(),
                estimate.getStatus(), estimate.getReservationEventId(), estimate.getSentEventId(),
                estimate.getDecisionExpiresAt(), estimate.getDecidedAt(), estimate.getDecision());
        assertEquals(EstimateStatus.REJECTED, restored.getStatus());
        assertEquals(EstimateDecision.REJECTED, restored.getDecision());
        assertEquals(reservation, restored.getReservationEventId());
        assertEquals(sent, restored.getSentEventId());
        assertEquals("customer@example.com", restored.getCustomerEmail());
    }

    @Test
    @DisplayName("não permite decidir antes da notificação enviada")
    void rejectsDecisionBeforeNotification() {
        Estimate estimate = create(List.of(item()));
        assertThrows(IllegalStateException.class, () -> estimate.approve(OffsetDateTime.now()));
        assertThrows(IllegalStateException.class, () -> estimate.reject(OffsetDateTime.now()));
        assertThrows(IllegalStateException.class, () -> estimate.markSentToCustomer(UUID.randomUUID()));
    }

    private static Estimate create(List<EstimateItem> items) {
        return Estimate.create(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), "customer@example.com",
                UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), items, OffsetDateTime.now());
    }

    private static EstimateItem item() {
        return new EstimateItem(UUID.randomUUID(), EstimateItemType.SERVICE, "Inspection", 1,
                new BigDecimal("90.00"));
    }
}
