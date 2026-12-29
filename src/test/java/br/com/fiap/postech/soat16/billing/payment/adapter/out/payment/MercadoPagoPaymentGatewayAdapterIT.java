package br.com.fiap.postech.soat16.billing.payment.adapter.out.payment;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.equalToJson;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.math.BigDecimal;
import java.util.UUID;
import java.util.function.Supplier;

import jakarta.inject.Inject;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import com.github.tomakehurst.wiremock.WireMockServer;

import br.com.fiap.postech.soat16.billing.payment.application.port.out.PaymentGatewayPort;
import br.com.fiap.postech.soat16.billing.payment.domain.model.PaymentOrder;
import br.com.fiap.postech.soat16.billing.payment.domain.model.PaymentOrderStatus;
import br.com.fiap.postech.soat16.billing.shared.test.infrastructure.MercadoPagoWireMockResource;
import br.com.fiap.postech.soat16.billing.shared.test.infrastructure.PostgresTestResource;

import io.quarkus.test.common.QuarkusTestResource;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.TestProfile;
import io.quarkus.vertx.VertxContextSupport;
import io.smallrye.mutiny.Uni;

@QuarkusTest
@TestProfile(MercadoPagoTestProfile.class)
@QuarkusTestResource(PostgresTestResource.class)
@QuarkusTestResource(MercadoPagoWireMockResource.class)
@DisplayName("Gateway Mercado Pago — API de Orders com QR dinâmico")
class MercadoPagoPaymentGatewayAdapterIT {
    private static final String ORDER_ID = "ORD01JQ4S4KY8HWQ6NA5PXB65B3D3";
    private static final String ORDERS_PATH = "/v1/orders";

    @Inject PaymentGatewayPort gateway;

    WireMockServer mercadoPago;

    private final UUID chargeId = UUID.randomUUID();
    private final UUID workOrderId = UUID.randomUUID();

    @BeforeEach
    void resetMercadoPago() {
        mercadoPago.resetAll();
    }

    @Test
    @DisplayName("cria a order de QR dinâmico com chave de idempotência e referência da cobrança")
    void createsDynamicQrOrder() {
        mercadoPago.stubFor(post(ORDERS_PATH).willReturn(aResponse().withStatus(201)
                .withHeader("Content-Type", "application/json")
                .withBody(MercadoPagoOrderFixture.created(ORDER_ID, chargeId, "125.50"))));

        PaymentOrder order = create();

        assertEquals(ORDER_ID, order.id());
        assertEquals(PaymentOrderStatus.OPEN, order.status());
        assertEquals(MercadoPagoOrderFixture.QR_DATA, order.qrData());
        mercadoPago.verify(1, postRequestedFor(urlEqualTo(ORDERS_PATH))
                .withHeader("Authorization", equalTo("Bearer " + MercadoPagoWireMockResource.ACCESS_TOKEN))
                .withHeader("X-Idempotency-Key", equalTo(workOrderId.toString()))
                .withRequestBody(equalToJson("""
                        {"type":"qr","total_amount":"125.50","external_reference":"%s",
                         "description":"Ordem de serviço da oficina","expiration_time":"PT168H",
                         "config":{"qr":{"external_pos_id":"OFICINACAIXA01","mode":"dynamic"}},
                         "transactions":{"payments":[{"amount":"125.50"}]},
                         "items":[{"title":"Ordem de serviço","unit_price":"125.50","quantity":1,"unit_measure":"unit"}]}
                        """.formatted(chargeId))));
    }

    @Test
    @DisplayName("consulta a order paga com valor, moeda e referência")
    void findsPaidOrder() {
        stubOrder(MercadoPagoOrderFixture.processed(ORDER_ID, chargeId, "125.50", "125.50"));

        PaymentOrder order = await(() -> gateway.findOrder(ORDER_ID));

        assertEquals(new PaymentOrder(ORDER_ID, PaymentOrderStatus.PAID, chargeId.toString(),
                new BigDecimal("125.50"), new BigDecimal("125.50"), "BRL", MercadoPagoOrderFixture.QR_DATA), order);
        mercadoPago.verify(getRequestedFor(urlEqualTo(ORDERS_PATH + "/" + ORDER_ID))
                .withHeader("Authorization", equalTo("Bearer " + MercadoPagoWireMockResource.ACCESS_TOKEN)));
    }

    @ParameterizedTest
    @CsvSource({"created,OPEN", "action_required,OPEN", "refunded,OPEN", "failed,DECLINED",
            "expired,EXPIRED", "canceled,EXPIRED"})
    @DisplayName("traduz o status da order; status desconhecido nunca vira pagamento")
    void translatesStatus(String status, PaymentOrderStatus expected) {
        stubOrder(MercadoPagoOrderFixture.finished(ORDER_ID, chargeId, "125.50", status));

        assertEquals(expected, await(() -> gateway.findOrder(ORDER_ID)).status());
    }

    @ParameterizedTest
    @ValueSource(ints = {400, 401, 404, 409, 423, 500})
    @DisplayName("erro HTTP é falha técnica, não recusa de pagamento")
    void failsOnHttpError(int status) {
        mercadoPago.stubFor(post(ORDERS_PATH).willReturn(aResponse().withStatus(status)
                .withHeader("Content-Type", "application/json").withBody("{\"errors\":[{\"code\":\"any\"}]}")));

        assertThrows(RuntimeException.class, this::create);
    }

    @Test
    @DisplayName("timeout é falha técnica, não recusa de pagamento")
    void failsOnTimeout() {
        mercadoPago.stubFor(post(ORDERS_PATH).willReturn(okJson(MercadoPagoOrderFixture.created(ORDER_ID, chargeId, "125.50"))
                .withFixedDelay(MercadoPagoWireMockResource.READ_TIMEOUT_MILLIS * 2)));

        assertThrows(RuntimeException.class, this::create);
    }

    private PaymentOrder create() {
        return await(() -> gateway.createOrder(chargeId, workOrderId, new BigDecimal("125.50"), "BRL",
                workOrderId.toString()));
    }

    private void stubOrder(String body) {
        mercadoPago.stubFor(get(ORDERS_PATH + "/" + ORDER_ID).willReturn(okJson(body)));
    }

    private static <T> T await(Supplier<Uni<T>> action) {
        try {
            return VertxContextSupport.subscribeAndAwait(action);
        } catch (RuntimeException exception) {
            throw exception;
        } catch (Throwable exception) {
            throw new IllegalStateException("Falha ao aguardar o gateway", exception);
        }
    }
}
