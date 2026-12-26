package br.com.fiap.postech.soat16.billing.payment.application;

import java.util.List;
import java.util.UUID;

import jakarta.enterprise.context.ApplicationScoped;

import br.com.fiap.postech.soat16.billing.payment.application.command.ExecutionCompletedCommand;
import br.com.fiap.postech.soat16.billing.payment.application.command.PendingChargeCommand;
import br.com.fiap.postech.soat16.billing.payment.application.port.out.ChargePersistencePort;
import br.com.fiap.postech.soat16.billing.payment.application.port.out.PaymentInboxPort;
import br.com.fiap.postech.soat16.billing.payment.domain.model.PaymentOrder;
import br.com.fiap.postech.soat16.billing.payment.domain.model.PaymentOutcome;

import io.quarkus.hibernate.reactive.panache.common.WithSession;
import io.quarkus.hibernate.reactive.panache.common.WithTransaction;
import io.smallrye.mutiny.Uni;
import lombok.RequiredArgsConstructor;

@ApplicationScoped
@RequiredArgsConstructor
public class PaymentService {
    private final PaymentInboxPort inbox;
    private final ChargePersistencePort charges;

    @WithTransaction
    public Uni<Boolean> processExecutionCompleted(ExecutionCompletedCommand command) {
        return inbox.claim(command.eventId(), command.workOrderId(), "execution.completed")
                .flatMap(claimed -> claimed ? charges.createFromExecution(command) : Uni.createFrom().item(false));
    }

    @WithTransaction
    public Uni<List<PendingChargeCommand>> leasePending(int limit) {
        return charges.leasePending(limit);
    }

    @WithTransaction
    public Uni<Void> recordOutcome(UUID chargeId, PaymentOutcome outcome, String traceparent) {
        return charges.recordOutcome(chargeId, outcome, traceparent);
    }

    @WithTransaction
    public Uni<Void> registerGatewayOrder(UUID chargeId, PaymentOrder order) {
        return charges.registerGatewayOrder(chargeId, order.id(), order.qrData());
    }

    @WithTransaction
    public Uni<Void> discardGatewayOrder(UUID chargeId, String orderId) {
        return charges.discardGatewayOrder(chargeId, orderId);
    }

    @WithSession
    public Uni<PendingChargeCommand> findPendingByGatewayOrder(String orderId) {
        return charges.findPendingByGatewayOrder(orderId);
    }

    @WithSession
    public Uni<PendingChargeCommand> findCustomerCharge(UUID workOrderId, UUID customerId) {
        return charges.findCustomerCharge(workOrderId, customerId);
    }
}
