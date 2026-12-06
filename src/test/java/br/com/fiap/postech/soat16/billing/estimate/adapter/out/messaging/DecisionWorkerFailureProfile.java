package br.com.fiap.postech.soat16.billing.estimate.adapter.out.messaging;

import java.util.Set;

import io.quarkus.test.junit.QuarkusTestProfile;

public class DecisionWorkerFailureProfile implements QuarkusTestProfile {
    @Override
    public Set<Class<?>> getEnabledAlternatives() {
        return Set.of(FailingReactiveMailer.class);
    }
}
