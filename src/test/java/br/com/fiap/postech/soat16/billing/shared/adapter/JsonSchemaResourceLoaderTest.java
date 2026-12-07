package br.com.fiap.postech.soat16.billing.shared.adapter;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;

import com.networknt.schema.JsonSchemaFactory;
import com.networknt.schema.SchemaValidatorsConfig;
import com.networknt.schema.SpecVersion;

import br.com.fiap.postech.soat16.billing.payment.adapter.out.messaging.PaymentEventEncoder;

class JsonSchemaResourceLoaderTest {
    @Test
    void loadsSchemaFromTheServiceResourceRoot() {
        var factory = JsonSchemaFactory.getInstance(SpecVersion.VersionFlag.V202012);
        assertNotNull(JsonSchemaResourceLoader.load(PaymentEventEncoder.class, factory,
                new SchemaValidatorsConfig(), "payment-confirmed", "payment"));
    }

    @Test
    void failsClearlyWhenSchemaIsMissing() {
        var factory = JsonSchemaFactory.getInstance(SpecVersion.VersionFlag.V202012);
        var exception = assertThrows(IllegalStateException.class, () -> JsonSchemaResourceLoader.load(
                PaymentEventEncoder.class, factory, new SchemaValidatorsConfig(), "absent", "payment"));
        org.junit.jupiter.api.Assertions.assertEquals("Missing payment schema: absent", exception.getMessage());
    }
}
