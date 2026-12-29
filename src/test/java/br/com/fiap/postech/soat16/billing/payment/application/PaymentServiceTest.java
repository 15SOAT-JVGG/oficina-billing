package br.com.fiap.postech.soat16.billing.payment.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import br.com.fiap.postech.soat16.billing.payment.application.command.ExecutionCompletedCommand;
import br.com.fiap.postech.soat16.billing.payment.application.command.PendingChargeCommand;
import br.com.fiap.postech.soat16.billing.payment.application.port.out.ChargePersistencePort;
import br.com.fiap.postech.soat16.billing.payment.application.port.out.PaymentInboxPort;
import br.com.fiap.postech.soat16.billing.payment.domain.model.PaymentOutcome;

import io.smallrye.mutiny.Uni;

@ExtendWith(MockitoExtension.class)
@DisplayName("PaymentService — cobrança após conclusão")
class PaymentServiceTest {
    @Mock PaymentInboxPort inbox;
    @Mock ChargePersistencePort charges;

    @Test
    @DisplayName("cria cobrança apenas para a primeira conclusão recebida")
    void processesExecutionExactlyOnce() {
        var command = command();
        when(inbox.claim(command.eventId(), command.workOrderId(), "execution.completed"))
                .thenReturn(Uni.createFrom().item(true));
        when(charges.createFromExecution(command)).thenReturn(Uni.createFrom().item(true));

        assertTrue(new PaymentService(inbox, charges).processExecutionCompleted(command).await().indefinitely());
        verify(charges).createFromExecution(command);
    }

    @Test
    @DisplayName("ignora evento repetido sem criar outra cobrança")
    void ignoresDuplicateExecution() {
        var command = command();
        when(inbox.claim(command.eventId(), command.workOrderId(), "execution.completed"))
                .thenReturn(Uni.createFrom().item(false));

        assertFalse(new PaymentService(inbox, charges).processExecutionCompleted(command).await().indefinitely());
    }

    @Test
    @DisplayName("registra resultado explícito de pagamento")
    void recordsGatewayDecision() {
        UUID chargeId = UUID.randomUUID();
        when(charges.recordOutcome(chargeId, PaymentOutcome.APPROVED, "trace"))
                .thenReturn(Uni.createFrom().voidItem());

        new PaymentService(inbox, charges).recordOutcome(chargeId, PaymentOutcome.APPROVED, "trace")
                .await().indefinitely();

        verify(charges).recordOutcome(chargeId, PaymentOutcome.APPROVED, "trace");
    }

    @Test
    @DisplayName("delega a consulta e o lease de cobranças pendentes")
    void delegatesPendingChargeQueries() {
        var charge = new PendingChargeCommand(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                "customer@example.invalid", UUID.randomUUID(), UUID.randomUUID(), new BigDecimal("15.00"), "BRL",
                OffsetDateTime.now(), UUID.randomUUID(), UUID.randomUUID(), "idempotency", "trace", null);
        when(charges.leasePending(4)).thenReturn(Uni.createFrom().item(java.util.List.of(charge)));
        when(charges.findCustomerCharge(charge.workOrderId(), charge.customerId()))
                .thenReturn(Uni.createFrom().item(charge));

        var service = new PaymentService(inbox, charges);

        assertEquals(java.util.List.of(charge), service.leasePending(4).await().indefinitely());
        assertEquals(charge, service.findCustomerCharge(charge.workOrderId(), charge.customerId()).await().indefinitely());
        verify(charges).leasePending(4);
        verify(charges).findCustomerCharge(charge.workOrderId(), charge.customerId());
    }

    private ExecutionCompletedCommand command() {
        return new ExecutionCompletedCommand(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), OffsetDateTime.now(),
                new BigDecimal("125.50"), "00-trace");
    }
}
