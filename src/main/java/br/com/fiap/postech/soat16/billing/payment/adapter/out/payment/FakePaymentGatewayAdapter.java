package br.com.fiap.postech.soat16.billing.payment.adapter.out.payment;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.TimeoutException;

import jakarta.enterprise.context.ApplicationScoped;

import org.eclipse.microprofile.config.inject.ConfigProperty;

import br.com.fiap.postech.soat16.billing.payment.application.port.out.PaymentGatewayPort;
import br.com.fiap.postech.soat16.billing.payment.domain.model.PaymentOrder;
import br.com.fiap.postech.soat16.billing.payment.domain.model.PaymentOrderStatus;

import io.quarkus.arc.profile.IfBuildProfile;
import io.smallrye.mutiny.Uni;

/**
 * Gateway determinístico para desenvolvimento, testes e Docker Compose. O perfil {@code local} só existe em
 * imagens construídas com {@code QUARKUS_BUILD_PROFILE=local}; as demais usam o Mercado Pago. O id da order
 * carrega cobrança e valor, para a consulta funcionar mesmo depois de um reinício.
 */
@ApplicationScoped
@IfBuildProfile(anyOf = {"dev", "test", "local"})
public class FakePaymentGatewayAdapter implements PaymentGatewayPort {
    private static final String CURRENCY = "BRL";
    private static final String SEPARATOR = "_";

    @ConfigProperty(name = "app.payment.fake.outcome", defaultValue = "PENDING")
    String outcome;

    @ConfigProperty(name = "app.payment.fake.delay", defaultValue = "0s")
    Duration delay;

    @Override
    public Uni<PaymentOrder> createOrder(UUID chargeId, UUID workOrderId, BigDecimal amount, String currency,
            String idempotencyKey) {
        if (!idempotencyKey.startsWith(workOrderId.toString()) || amount.signum() <= 0 || !CURRENCY.equals(currency)) {
            return Uni.createFrom().failure(new IllegalArgumentException("Invalid fake payment request"));
        }
        return respond("FAKE" + SEPARATOR + chargeId + SEPARATOR + amount.toPlainString());
    }

    @Override
    public Uni<PaymentOrder> findOrder(String orderId) {
        return respond(orderId);
    }

    private Uni<PaymentOrder> respond(String orderId) {
        if ("TIMEOUT".equalsIgnoreCase(outcome)) {
            return Uni.createFrom().failure(new TimeoutException("Fake payment timeout"));
        }
        PaymentOrderStatus status;
        if ("APPROVED".equalsIgnoreCase(outcome)) {
            status = PaymentOrderStatus.PAID;
        } else if ("DECLINED".equalsIgnoreCase(outcome)) {
            status = PaymentOrderStatus.DECLINED;
        } else if ("PENDING".equalsIgnoreCase(outcome)) {
            status = PaymentOrderStatus.OPEN;
        } else {
            return Uni.createFrom().failure(new IllegalStateException("Unknown fake payment outcome"));
        }
        String[] parts = orderId.split(SEPARATOR);
        var amount = new BigDecimal(parts[2]);
        var order = new PaymentOrder(orderId, status, parts[1], amount,
                status == PaymentOrderStatus.PAID ? amount : BigDecimal.ZERO, CURRENCY, "fake-qr-" + parts[1]);
        return delay.isZero() ? Uni.createFrom().item(order)
                : Uni.createFrom().item(order).onItem().delayIt().by(delay);
    }
}
