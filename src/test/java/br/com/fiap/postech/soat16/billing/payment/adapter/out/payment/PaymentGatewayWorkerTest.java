package br.com.fiap.postech.soat16.billing.payment.adapter.out.payment;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import br.com.fiap.postech.soat16.billing.payment.application.PaymentReconciliationService;
import br.com.fiap.postech.soat16.billing.payment.application.PaymentService;
import br.com.fiap.postech.soat16.billing.payment.application.command.PendingChargeCommand;

import io.smallrye.mutiny.Uni;

@DisplayName("PaymentGatewayWorker — cobranças pendentes")
class PaymentGatewayWorkerTest {
    @Test
    @DisplayName("falha de uma cobrança não impede as outras do lote")
    void advancesEveryLeasedChargeDespiteFailures() {
        var payments = mock(PaymentService.class);
        var reconciliation = mock(PaymentReconciliationService.class);
        var failing = charge();
        var healthy = charge();
        when(payments.leasePending(10)).thenReturn(Uni.createFrom().item(List.of(failing, healthy)));
        when(reconciliation.advance(failing))
                .thenReturn(Uni.createFrom().failure(new IllegalStateException("gateway unavailable")));
        when(reconciliation.advance(healthy)).thenReturn(Uni.createFrom().voidItem());

        new PaymentGatewayWorker(payments, reconciliation).processNextBatch().await().indefinitely();

        verify(reconciliation).advance(healthy);
    }

    private static PendingChargeCommand charge() {
        return new PendingChargeCommand(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                "customer@example.test", UUID.randomUUID(), UUID.randomUUID(), new BigDecimal("25.50"), "BRL",
                OffsetDateTime.now(), UUID.randomUUID(), UUID.randomUUID(), "key", "trace", null);
    }
}
