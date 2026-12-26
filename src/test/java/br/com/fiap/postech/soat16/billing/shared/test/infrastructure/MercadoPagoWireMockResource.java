package br.com.fiap.postech.soat16.billing.shared.test.infrastructure;

import java.util.Map;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.core.WireMockConfiguration;

import io.quarkus.test.common.QuarkusTestResourceLifecycleManager;

/** Imita a API de Orders do Mercado Pago e entrega ao serviço credenciais fictícias. */
public class MercadoPagoWireMockResource implements QuarkusTestResourceLifecycleManager {
    public static final String ACCESS_TOKEN = "fake-access-token";
    public static final String WEBHOOK_SECRET = "fake-webhook-secret";
    public static final String EXTERNAL_POS_ID = "OFICINACAIXA01";
    public static final int READ_TIMEOUT_MILLIS = 1000;

    private final WireMockServer server = new WireMockServer(WireMockConfiguration.options().dynamicPort());

    @Override
    public Map<String, String> start() {
        server.start();
        return Map.of(
                "quarkus.rest-client.mercado-pago.url", server.baseUrl(),
                "quarkus.rest-client.mercado-pago.read-timeout", String.valueOf(READ_TIMEOUT_MILLIS),
                "app.payment.mercado-pago.access-token", ACCESS_TOKEN,
                "app.payment.mercado-pago.external-pos-id", EXTERNAL_POS_ID,
                "app.payment.mercado-pago.webhook-secret", WEBHOOK_SECRET);
    }

    @Override
    public void inject(TestInjector injector) {
        injector.injectIntoFields(server, new TestInjector.MatchesType(WireMockServer.class));
    }

    @Override
    public void stop() {
        server.stop();
    }
}
