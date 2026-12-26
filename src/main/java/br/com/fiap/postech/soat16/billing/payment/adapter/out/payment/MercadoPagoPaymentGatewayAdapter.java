package br.com.fiap.postech.soat16.billing.payment.adapter.out.payment;

import java.math.BigDecimal;
import java.util.Optional;
import java.util.UUID;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.ws.rs.WebApplicationException;

import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.eclipse.microprofile.rest.client.inject.RestClient;

import br.com.fiap.postech.soat16.billing.payment.application.port.out.PaymentGatewayPort;
import br.com.fiap.postech.soat16.billing.payment.domain.model.PaymentOrder;

import io.quarkus.arc.profile.UnlessBuildProfile;
import io.smallrye.mutiny.Uni;

/** Gateway real. Sem credencial configurada falha fechado: a cobrança continua pendente. */
@ApplicationScoped
@UnlessBuildProfile(anyOf = {"dev", "test", "local"})
public class MercadoPagoPaymentGatewayAdapter implements PaymentGatewayPort {
    @RestClient
    MercadoPagoOrdersClient orders;

    @ConfigProperty(name = "app.payment.mercado-pago.access-token")
    Optional<String> accessToken;

    @ConfigProperty(name = "app.payment.mercado-pago.external-pos-id")
    Optional<String> externalPosId;

    @ConfigProperty(name = "app.payment.mercado-pago.order-expiration")
    String orderExpiration;

    @Override
    public Uni<PaymentOrder> createOrder(UUID chargeId, UUID workOrderId, BigDecimal amount, String currency,
            String idempotencyKey) {
        return Uni.createFrom().deferred(() -> orders.create(authorization(), idempotencyKey,
                MercadoPagoOrderRequest.dynamicQr(chargeId, amount, required(externalPosId, "external POS id"),
                        orderExpiration))).onFailure(WebApplicationException.class).transform(
                                MercadoPagoPaymentGatewayAdapter::technicalFailure)
                .map(MercadoPagoOrderResponse::toDomain);
    }

    @Override
    public Uni<PaymentOrder> findOrder(String orderId) {
        return Uni.createFrom().deferred(() -> orders.find(authorization(), orderId))
                .onFailure(WebApplicationException.class)
                .transform(MercadoPagoPaymentGatewayAdapter::technicalFailure)
                .map(MercadoPagoOrderResponse::toDomain);
    }

    // Sem isto o status devolvido pelo Mercado Pago (um 401, por exemplo) viraria a resposta do nosso webhook.
    private static Throwable technicalFailure(Throwable failure) {
        int status = ((WebApplicationException) failure).getResponse().getStatus();
        return new IllegalStateException("Mercado Pago answered HTTP " + status, failure);
    }

    private String authorization() {
        return "Bearer " + required(accessToken, "access token");
    }

    private static String required(Optional<String> value, String name) {
        return value.filter(text -> !text.isBlank())
                .orElseThrow(() -> new IllegalStateException("Mercado Pago " + name + " is not configured"));
    }
}
