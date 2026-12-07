package br.com.fiap.postech.soat16.billing.payment.application.port.out;

import java.math.BigDecimal;
import java.util.UUID;

import br.com.fiap.postech.soat16.billing.payment.domain.model.PaymentOutcome;

import io.smallrye.mutiny.Uni;

@FunctionalInterface
public interface PaymentGatewayPort {
    Uni<PaymentOutcome> charge(UUID chargeId, UUID workOrderId, BigDecimal amount, String currency,
            String idempotencyKey);
}
