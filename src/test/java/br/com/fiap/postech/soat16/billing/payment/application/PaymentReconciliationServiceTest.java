package br.com.fiap.postech.soat16.billing.payment.application;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import br.com.fiap.postech.soat16.billing.payment.application.command.PendingChargeCommand;
import br.com.fiap.postech.soat16.billing.payment.application.port.out.PaymentGatewayPort;
import br.com.fiap.postech.soat16.billing.payment.domain.model.PaymentOrder;
import br.com.fiap.postech.soat16.billing.payment.domain.model.PaymentOrderStatus;
import br.com.fiap.postech.soat16.billing.payment.domain.model.PaymentOutcome;

import io.smallrye.mutiny.Uni;

@ExtendWith(MockitoExtension.class)
@DisplayName("PaymentReconciliationService — da cobrança pendente à decisão")
class PaymentReconciliationServiceTest {
    private static final BigDecimal AMOUNT = new BigDecimal("125.50");
    private static final String ORDER_ID = "ORD01";
    private static final String QR = "qr-data";

    @Mock PaymentService payments;
    @Mock PaymentGatewayPort gateway;
    @InjectMocks PaymentReconciliationService reconciliation;

    private final UUID chargeId = UUID.randomUUID();

    @Test
    @DisplayName("cobrança sem order cria e registra uma, e continua pendente")
    void issuesOrder() {
        var charge = charge(null);
        var order = order(PaymentOrderStatus.OPEN, ORDER_ID, QR, AMOUNT);
        whenCreating(charge, order);
        when(payments.registerGatewayOrder(chargeId, order)).thenReturn(Uni.createFrom().voidItem());

        reconciliation.advance(charge).await().indefinitely();

        verify(payments).registerGatewayOrder(chargeId, order);
        verifyNoMoreInteractions(payments);
    }

    @Test
    @DisplayName("order criada sem id ou sem QR é falha técnica e não é registrada")
    void refusesIncompleteOrder() {
        var charge = charge(null);
        whenCreating(charge, order(PaymentOrderStatus.OPEN, null, QR, AMOUNT));
        assertThrows(IllegalStateException.class, () -> reconciliation.advance(charge).await().indefinitely());
        whenCreating(charge, order(PaymentOrderStatus.OPEN, ORDER_ID, null, AMOUNT));
        assertThrows(IllegalStateException.class, () -> reconciliation.advance(charge).await().indefinitely());

        verifyNoInteractions(payments);
    }

    @Test
    @DisplayName("order paga aprova e order recusada recusa a cobrança")
    void recordsDecision() {
        var charge = charge(ORDER_ID);
        when(payments.recordOutcome(any(), any(), any())).thenReturn(Uni.createFrom().voidItem());

        whenFinding(order(PaymentOrderStatus.PAID, ORDER_ID, QR, AMOUNT));
        reconciliation.advance(charge).await().indefinitely();
        verify(payments).recordOutcome(chargeId, PaymentOutcome.APPROVED, "trace");

        whenFinding(order(PaymentOrderStatus.DECLINED, ORDER_ID, QR, AMOUNT));
        reconciliation.advance(charge).await().indefinitely();
        verify(payments).recordOutcome(chargeId, PaymentOutcome.DECLINED, "trace");
    }

    @Test
    @DisplayName("order expirada é descartada")
    void discardsExpiredOrder() {
        whenFinding(order(PaymentOrderStatus.EXPIRED, ORDER_ID, QR, AMOUNT));
        when(payments.discardGatewayOrder(chargeId, ORDER_ID)).thenReturn(Uni.createFrom().voidItem());

        reconciliation.advance(charge(ORDER_ID)).await().indefinitely();

        verify(payments).discardGatewayOrder(chargeId, ORDER_ID);
    }

    @Test
    @DisplayName("order divergente não muda a cobrança")
    void ignoresDivergentOrder() {
        whenFinding(order(PaymentOrderStatus.PAID, ORDER_ID, QR, BigDecimal.ONE));

        reconciliation.advance(charge(ORDER_ID)).await().indefinitely();

        verifyNoInteractions(payments);
    }

    @Test
    @DisplayName("notificação só consulta o gateway quando a order é de uma cobrança pendente")
    void looksUpOnlyPendingCharges() {
        when(payments.findPendingByGatewayOrder("unknown")).thenReturn(Uni.createFrom().nullItem());
        reconciliation.reconcileOrder("unknown").await().indefinitely();
        verify(gateway, never()).findOrder(any());

        when(payments.findPendingByGatewayOrder(ORDER_ID)).thenReturn(Uni.createFrom().item(charge(ORDER_ID)));
        whenFinding(order(PaymentOrderStatus.OPEN, ORDER_ID, QR, AMOUNT));
        reconciliation.reconcileOrder(ORDER_ID).await().indefinitely();
        verify(gateway).findOrder(ORDER_ID);
    }

    private void whenCreating(PendingChargeCommand charge, PaymentOrder order) {
        when(gateway.createOrder(chargeId, charge.workOrderId(), AMOUNT, "BRL", "key"))
                .thenReturn(Uni.createFrom().item(order));
    }

    private void whenFinding(PaymentOrder order) {
        when(gateway.findOrder(ORDER_ID)).thenReturn(Uni.createFrom().item(order));
    }

    private PaymentOrder order(PaymentOrderStatus status, String id, String qrData, BigDecimal amount) {
        return new PaymentOrder(id, status, chargeId.toString(), amount, amount, "BRL", qrData);
    }

    private PendingChargeCommand charge(String orderId) {
        return new PendingChargeCommand(chargeId, UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                "customer@example.test", UUID.randomUUID(), UUID.randomUUID(), AMOUNT, "BRL", OffsetDateTime.now(),
                UUID.randomUUID(), UUID.randomUUID(), "key", "trace", orderId);
    }
}
