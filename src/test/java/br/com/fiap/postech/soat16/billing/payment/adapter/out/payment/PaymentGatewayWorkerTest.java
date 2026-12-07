package br.com.fiap.postech.soat16.billing.payment.adapter.out.payment;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import br.com.fiap.postech.soat16.billing.payment.application.PaymentService;
import br.com.fiap.postech.soat16.billing.payment.application.command.PendingChargeCommand;
import br.com.fiap.postech.soat16.billing.payment.application.port.out.PaymentGatewayPort;
import br.com.fiap.postech.soat16.billing.payment.domain.model.PaymentOutcome;

import io.smallrye.mutiny.Uni;

class PaymentGatewayWorkerTest {
    @Test
    void chargesLeasedPaymentsAndRecordsOutcomes() {
        var payments = mock(PaymentService.class);
        var gateway = mock(PaymentGatewayPort.class);
        UUID chargeId = UUID.randomUUID();
        UUID workOrderId = UUID.randomUUID();
        String traceparent = "00-trace";
        var charge = new PendingChargeCommand(chargeId, UUID.randomUUID(), workOrderId, UUID.randomUUID(),
                "customer@example.test", UUID.randomUUID(), UUID.randomUUID(), new BigDecimal("25.50"), "BRL",
                OffsetDateTime.now(), UUID.randomUUID(), UUID.randomUUID(), "key", traceparent);
        when(payments.leasePending(10)).thenReturn(Uni.createFrom().item(List.of(charge)));
        when(gateway.charge(chargeId, workOrderId, charge.amount(), charge.currency(), "key"))
                .thenReturn(Uni.createFrom().item(PaymentOutcome.APPROVED));
        when(payments.recordOutcome(chargeId, PaymentOutcome.APPROVED, traceparent))
                .thenReturn(Uni.createFrom().voidItem());

        new PaymentGatewayWorker(payments, gateway).processNextBatch().await().indefinitely();

        verify(gateway).charge(chargeId, workOrderId, charge.amount(), "BRL", "key");
        verify(payments).recordOutcome(chargeId, PaymentOutcome.APPROVED, traceparent);
    }

    @Test
    void leavesChargePendingWhenGatewayFails() {
        var payments = mock(PaymentService.class);
        var gateway = mock(PaymentGatewayPort.class);
        UUID chargeId = UUID.randomUUID();
        UUID workOrderId = UUID.randomUUID();
        var charge = new PendingChargeCommand(chargeId, UUID.randomUUID(), workOrderId, UUID.randomUUID(),
                "customer@example.test", UUID.randomUUID(), UUID.randomUUID(), new BigDecimal("25.50"), "BRL",
                OffsetDateTime.now(), UUID.randomUUID(), UUID.randomUUID(), "key", "trace");
        when(payments.leasePending(10)).thenReturn(Uni.createFrom().item(List.of(charge)));
        when(gateway.charge(chargeId, workOrderId, charge.amount(), charge.currency(), "key"))
                .thenReturn(Uni.createFrom().failure(new IllegalStateException("gateway unavailable")));

        new PaymentGatewayWorker(payments, gateway).processNextBatch().await().indefinitely();

        verify(payments, never()).recordOutcome(chargeId, PaymentOutcome.APPROVED, "trace");
        verify(payments, never()).recordOutcome(chargeId, PaymentOutcome.DECLINED, "trace");
    }
}
