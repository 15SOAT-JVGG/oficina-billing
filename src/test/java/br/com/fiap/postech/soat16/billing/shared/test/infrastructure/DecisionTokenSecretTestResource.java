package br.com.fiap.postech.soat16.billing.shared.test.infrastructure;

import java.security.SecureRandom;
import java.util.Base64;
import java.util.Map;

import io.quarkus.test.common.QuarkusTestResourceLifecycleManager;

public class DecisionTokenSecretTestResource implements QuarkusTestResourceLifecycleManager {
    @Override
    public Map<String, String> start() {
        byte[] key = new byte[32];
        new SecureRandom().nextBytes(key);
        return Map.of("app.estimate.decision-token-secret", Base64.getEncoder().encodeToString(key),
                "quarkus.mailer.mock", "true");
    }
    @Override public void stop() { }
}
