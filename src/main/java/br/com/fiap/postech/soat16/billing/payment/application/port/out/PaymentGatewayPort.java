package br.com.fiap.postech.soat16.billing.payment.application.port.out;

import java.math.BigDecimal;
import java.util.UUID;

import br.com.fiap.postech.soat16.billing.payment.domain.model.PaymentOrder;

import io.smallrye.mutiny.Uni;

/** Falha do {@code Uni} é falha técnica (erro, timeout, configuração ausente) e nunca significa recusa. */
public interface PaymentGatewayPort {
    /** Repetir a chamada com a mesma {@code idempotencyKey} devolve a mesma order. */
    Uni<PaymentOrder> createOrder(UUID chargeId, UUID workOrderId, BigDecimal amount, String currency,
            String idempotencyKey);

    Uni<PaymentOrder> findOrder(String orderId);
}
