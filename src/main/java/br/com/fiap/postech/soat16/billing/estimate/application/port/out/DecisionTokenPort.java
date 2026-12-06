package br.com.fiap.postech.soat16.billing.estimate.application.port.out;

import java.util.UUID;

public interface DecisionTokenPort {
    String issue(UUID tokenId, String action);
    boolean verify(String token);
    UUID tokenId(String token);
    String action(String token);
}
