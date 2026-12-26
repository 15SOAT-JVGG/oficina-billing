package br.com.fiap.postech.soat16.billing.payment.application;

import jakarta.enterprise.context.ApplicationScoped;

import br.com.fiap.postech.soat16.billing.payment.application.command.PendingChargeCommand;
import br.com.fiap.postech.soat16.billing.payment.application.port.out.PaymentGatewayPort;
import br.com.fiap.postech.soat16.billing.payment.domain.model.PaymentOrder;
import br.com.fiap.postech.soat16.billing.payment.domain.model.PaymentOutcome;

import io.quarkus.logging.Log;
import io.smallrye.mutiny.Uni;
import lombok.RequiredArgsConstructor;

/**
 * Leva uma cobrança pendente até a decisão do gateway. Webhook e worker periódico passam por aqui, e só a order
 * consultada na API decide. As chamadas HTTP ficam fora de transação; cada gravação é uma transação própria.
 */
@ApplicationScoped
@RequiredArgsConstructor
public class PaymentReconciliationService {
    private final PaymentService payments;
    private final PaymentGatewayPort gateway;

    public Uni<Void> advance(PendingChargeCommand charge) {
        return charge.gatewayOrderId() == null
                ? issueOrder(charge)
                : gateway.findOrder(charge.gatewayOrderId()).flatMap(order -> apply(charge, order));
    }

    /** Order desconhecida ou cobrança já decidida: não há o que mudar nem o que consultar. */
    public Uni<Void> reconcileOrder(String orderId) {
        return payments.findPendingByGatewayOrder(orderId)
                .flatMap(charge -> charge == null ? Uni.createFrom().voidItem() : advance(charge));
    }

    private Uni<Void> issueOrder(PendingChargeCommand charge) {
        return gateway.createOrder(charge.id(), charge.workOrderId(), charge.amount(), charge.currency(),
                charge.idempotencyKey()).flatMap(order -> {
                    if (order.id() == null || order.qrData() == null) {
                        return Uni.createFrom().failure(new IllegalStateException("Payment order has no id or QR data"));
                    }
                    return matches(charge, order)
                            ? payments.registerGatewayOrder(charge.id(), order).chain(() -> apply(charge, order))
                            : Uni.createFrom().voidItem();
                });
    }

    private Uni<Void> apply(PendingChargeCommand charge, PaymentOrder order) {
        if (!matches(charge, order)) {
            return Uni.createFrom().voidItem();
        }
        return switch (order.status()) {
            case OPEN -> Uni.createFrom().voidItem();
            case PAID -> payments.recordOutcome(charge.id(), PaymentOutcome.APPROVED, charge.traceparent());
            case DECLINED -> payments.recordOutcome(charge.id(), PaymentOutcome.DECLINED, charge.traceparent());
            case EXPIRED -> payments.discardGatewayOrder(charge.id(), order.id());
        };
    }

    private static boolean matches(PendingChargeCommand charge, PaymentOrder order) {
        boolean matches = order.matches(charge.id(), charge.amount(), charge.currency());
        if (!matches) {
            Log.errorf("Payment order %s does not match charge %s; charge remains pending", order.id(), charge.id());
        }
        return matches;
    }
}
