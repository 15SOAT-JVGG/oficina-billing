package br.com.fiap.postech.soat16.billing.payment.adapter.in.messaging;

import java.util.Map;

import io.quarkus.test.junit.QuarkusTestProfile;

public class PaymentWorkflowTestProfile implements QuarkusTestProfile {
    @Override
    public Map<String, String> getConfigOverrides() {
        return Map.of("quarkus.mailer.mock", "true", "quarkus.scheduler.enabled", "false");
    }
}
