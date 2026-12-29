package br.com.fiap.postech.soat16.billing.payment.adapter.in.rest.openapi;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.util.Set;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import br.com.fiap.postech.soat16.billing.shared.test.infrastructure.JwtKeyPairTestResource;
import br.com.fiap.postech.soat16.billing.shared.test.infrastructure.OpenApiContract;
import br.com.fiap.postech.soat16.billing.shared.test.infrastructure.PostgresTestResource;

import io.quarkus.test.common.QuarkusTestResource;
import io.quarkus.test.junit.QuarkusTest;

@QuarkusTest
@QuarkusTestResource(PostgresTestResource.class)
@QuarkusTestResource(JwtKeyPairTestResource.class)
@DisplayName("OpenAPI — contrato publicado do webhook do Mercado Pago")
class MercadoPagoWebhookOpenApiContractIT {
    @Test
    @DisplayName("POST documenta 200, 401 e 500, sem exigir JWT")
    void receive() {
        assertEquals(Set.of("200", "401", "500"),
                OpenApiContract.documentedStatuses("post", MercadoPagoWebhookControllerDocs.PATH));
        assertFalse(OpenApiContract.requiresBearerAuth("post", MercadoPagoWebhookControllerDocs.PATH));
    }
}
