package br.com.fiap.postech.soat16.billing.payment.application.port.out;

import java.util.List;
import java.util.UUID;

import br.com.fiap.postech.soat16.billing.payment.application.command.ExecutionCompletedCommand;
import br.com.fiap.postech.soat16.billing.payment.application.command.PendingChargeCommand;
import br.com.fiap.postech.soat16.billing.payment.domain.model.PaymentOutcome;

import io.smallrye.mutiny.Uni;

public interface ChargePersistencePort {
    Uni<Boolean> createFromExecution(ExecutionCompletedCommand command);
    Uni<List<PendingChargeCommand>> leasePending(int limit);
    Uni<Void> recordOutcome(UUID chargeId, PaymentOutcome outcome, String traceparent);
    Uni<Void> registerGatewayOrder(UUID chargeId, String orderId, String qrData);

    /** Libera a cobrança para uma order nova, com outra chave de idempotência e novo e-mail. */
    Uni<Void> discardGatewayOrder(UUID chargeId, String orderId);

    /** Emite {@code null} quando a order é desconhecida ou a cobrança já foi decidida. */
    Uni<PendingChargeCommand> findPendingByGatewayOrder(String orderId);
    Uni<PendingChargeCommand> findCustomerCharge(UUID workOrderId, UUID customerId);
}
