package br.com.fiap.postech.soat16.billing.payment.adapter.out.payment;

import java.math.BigDecimal;
import java.util.UUID;
import java.util.concurrent.TimeoutException;

import jakarta.enterprise.context.ApplicationScoped;

import br.com.fiap.postech.soat16.billing.payment.application.port.out.PaymentGatewayPort;
import br.com.fiap.postech.soat16.billing.payment.domain.model.PaymentOutcome;

import io.quarkus.arc.profile.UnlessBuildProfile;
import io.smallrye.mutiny.Uni;

/** Falha em modo fechado até o gateway real da issue #115 entrar no build de produção. */
@ApplicationScoped
@UnlessBuildProfile(anyOf = {"dev", "test", "local"})
public class UnavailablePaymentGatewayAdapter implements PaymentGatewayPort {
    @Override
    public Uni<PaymentOutcome> charge(UUID chargeId, UUID workOrderId, BigDecimal amount,
            String currency, String idempotencyKey) {
        return Uni.createFrom().failure(new TimeoutException("No production payment gateway is configured"));
    }
}
