package br.com.fiap.postech.soat16.billing.payment.adapter.out.payment;

import java.util.Map;

import io.quarkus.test.junit.QuarkusTestProfile;

/**
 * Perfil próprio, fora de {@code dev}, {@code test} e {@code local}: o build seleciona o gateway real, com a
 * mesma fiação da imagem de produção.
 */
public class MercadoPagoTestProfile implements QuarkusTestProfile {
    @Override
    public String getConfigProfile() {
        return "mercadopago-it";
    }

    @Override
    public Map<String, String> getConfigOverrides() {
        return Map.of("quarkus.mailer.mock", "true", "quarkus.scheduler.enabled", "false",
                "quarkus.log.console.json.enabled", "false");
    }
}
