package br.com.fiap.postech.soat16.billing.payment.adapter.out.messaging;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.networknt.schema.JsonSchemaFactory;
import com.networknt.schema.SchemaValidatorsConfig;
import com.networknt.schema.SpecVersion;

import br.com.fiap.postech.soat16.billing.payment.application.command.PendingChargeCommand;

@DisplayName("PaymentEventEncoder — eventos de cobrança")
class PaymentEventEncoderTest {
    private PaymentEventEncoder encoder;

    @BeforeEach
    void setUp() {
        encoder = new PaymentEventEncoder();
        encoder.initialize();
    }

    @Test
    @DisplayName("emite cobrança com schema e causation da conclusão")
    void encodesChargeIssued() throws Exception {
        var charge = charge();
        var event = new ObjectMapper().readTree(encoder.encode("billing.charge-issued", UUID.randomUUID(), charge));
        assertEquals("00000000-0000-4000-8000-000000000501", event.path("causationId").asText());
        assertEquals(charge.id().toString(), event.path("data").path("chargeId").asText());
        assertSchema("billing-charge-issued", event);
    }

    @Test
    @DisplayName("emite confirmação com schema e causation da cobrança emitida")
    void encodesPaymentConfirmed() throws Exception {
        var charge = charge();
        var event = new ObjectMapper().readTree(encoder.encode("payment.confirmed", UUID.randomUUID(), charge));
        assertEquals("00000000-0000-4000-8000-000000000114", event.path("causationId").asText());
        assertSchema("payment-confirmed", event);
    }

    @Test
    @DisplayName("rejeita tipo sem schema e dados incompatíveis com o schema")
    void rejectsUnsupportedTypeAndInvalidCharge() {
        var eventId = UUID.randomUUID();
        assertThrows(IllegalStateException.class, () -> encoder.encode("payment.unknown", eventId, charge()));
        PendingChargeCommand invalidCurrency = new PendingChargeCommand(charge().id(), charge().estimateId(),
                charge().workOrderId(), charge().customerId(), charge().customerEmail(), charge().sagaId(),
                charge().correlationId(), charge().amount(), "USD", charge().createdAt(), charge().executionEventId(),
                charge().chargeIssuedEventId(), charge().idempotencyKey(), charge().traceparent(), null);
        assertThrows(IllegalStateException.class, () -> encoder.encode("payment.confirmed", eventId, invalidCurrency));
    }

    private void assertSchema(String name, com.fasterxml.jackson.databind.JsonNode event) throws Exception {
        var config = new SchemaValidatorsConfig();
        config.setFormatAssertionsEnabled(true);
        var schema = JsonSchemaFactory.getInstance(SpecVersion.VersionFlag.V202012)
                .getSchema(getClass().getResourceAsStream("/events/v1/%s.schema.json".formatted(name)), config);
        assertTrue(schema.validate(event).isEmpty());
    }

    private PendingChargeCommand charge() {
        return new PendingChargeCommand(UUID.fromString("00000000-0000-4000-8000-000000000801"),
                UUID.fromString("00000000-0000-4000-8000-000000000701"),
                UUID.fromString("00000000-0000-4000-8000-000000000601"),
                UUID.fromString("00000000-0000-4000-8000-000000000901"), "customer@example.invalid",
                UUID.fromString("00000000-0000-4000-8000-000000000301"),
                UUID.fromString("00000000-0000-4000-8000-000000000401"), new BigDecimal("125.50"), "BRL",
                OffsetDateTime.parse("2026-12-06T12:00:00Z"),
                UUID.fromString("00000000-0000-4000-8000-000000000501"),
                UUID.fromString("00000000-0000-4000-8000-000000000114"),
                "00000000-0000-4000-8000-000000000601", null, null);
    }
}
