package br.com.fiap.postech.soat16.billing.payment.adapter.out.payment;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.UUID;

import jakarta.enterprise.context.ApplicationScoped;

import org.eclipse.microprofile.config.inject.ConfigProperty;

import br.com.fiap.postech.soat16.billing.payment.application.port.out.PaymentGatewayPort;
import br.com.fiap.postech.soat16.billing.payment.domain.model.PaymentOutcome;

import io.quarkus.arc.profile.IfBuildProfile;
import io.smallrye.mutiny.Uni;

/**
 * Gateway determinístico para desenvolvimento, testes e Docker Compose. O perfil {@code local} só existe em
 * imagens construídas com {@code QUARKUS_BUILD_PROFILE=local}; Mercado Pago pertence à issue #115.
 */
@ApplicationScoped
@IfBuildProfile(anyOf = {"dev", "test", "local"})
public class FakePaymentGatewayAdapter implements PaymentGatewayPort {
    @ConfigProperty(name = "app.payment.fake.outcome", defaultValue = "PENDING")
    String outcome;

    @ConfigProperty(name = "app.payment.fake.delay", defaultValue = "0s")
    Duration delay;

    @Override
    public Uni<PaymentOutcome> charge(UUID chargeId, UUID workOrderId, BigDecimal amount,
            String currency, String idempotencyKey) {
        if (!workOrderId.toString().equals(idempotencyKey) || amount.signum() <= 0 || !"BRL".equals(currency)) {
            return Uni.createFrom().failure(new IllegalArgumentException("Invalid fake payment request"));
        }
        if ("TIMEOUT".equalsIgnoreCase(outcome) || "PENDING".equalsIgnoreCase(outcome)) {
            return Uni.createFrom().failure(new java.util.concurrent.TimeoutException("Fake payment timeout"));
        }
        PaymentOutcome result;
        if ("APPROVED".equalsIgnoreCase(outcome)) {
            result = PaymentOutcome.APPROVED;
        } else if ("DECLINED".equalsIgnoreCase(outcome)) {
            result = PaymentOutcome.DECLINED;
        } else {
            return Uni.createFrom().failure(new IllegalStateException("Unknown fake payment outcome"));
        }
        return delay.isZero() ? Uni.createFrom().item(result)
                : Uni.createFrom().item(result).onItem().delayIt().by(delay);
    }
}
