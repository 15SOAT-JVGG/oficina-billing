package br.com.fiap.postech.soat16.billing.payment.adapter.out.messaging;

import java.io.IOException;
import java.io.InputStream;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

import jakarta.annotation.PostConstruct;
import jakarta.enterprise.context.ApplicationScoped;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.networknt.schema.JsonSchema;
import com.networknt.schema.JsonSchemaFactory;
import com.networknt.schema.SchemaValidatorsConfig;
import com.networknt.schema.SpecVersion;

import br.com.fiap.postech.soat16.billing.payment.application.command.PendingChargeCommand;

@ApplicationScoped
public class PaymentEventEncoder {
    private final ObjectMapper mapper = new ObjectMapper();
    private Map<String, JsonSchema> schemas;

    @PostConstruct
    void initialize() {
        var config = new SchemaValidatorsConfig();
        config.setFormatAssertionsEnabled(true);
        var factory = JsonSchemaFactory.getInstance(SpecVersion.VersionFlag.V202012);
        schemas = Map.of("billing.charge-issued", load(factory, config, "billing-charge-issued"),
                "payment.confirmed", load(factory, config, "payment-confirmed"),
                "payment.declined", load(factory, config, "payment-declined"));
    }

    public String encode(String type, UUID eventId, PendingChargeCommand charge) {
        ObjectNode root = mapper.createObjectNode();
        root.put("eventId", eventId.toString());
        root.put("type", type);
        root.put("version", 1);
        root.put("sagaId", charge.sagaId().toString());
        root.put("correlationId", charge.correlationId().toString());
        UUID causationId = "billing.charge-issued".equals(type)
                ? charge.executionEventId() : charge.chargeIssuedEventId();
        root.put("causationId", causationId.toString());
        root.put("workOrderId", charge.workOrderId().toString());
        root.put("occurredAt", Instant.now().toString());
        ObjectNode data = root.putObject("data");
        data.put("estimateId", charge.estimateId().toString());
        data.put("chargeId", charge.id().toString());
        data.put("amount", charge.amount());
        data.put("currency", charge.currency());
        JsonSchema schema = schemas.get(type);
        if (schema == null || !schema.validate(root).isEmpty()) {
            throw new IllegalStateException("Generated Billing payment event does not match its v1 schema");
        }
        return write(root);
    }

    private String write(JsonNode event) {
        try {
            return mapper.writeValueAsString(event);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Unable to serialize Billing payment event", exception);
        }
    }

    private JsonSchema load(JsonSchemaFactory factory, SchemaValidatorsConfig config, String name) {
        try (InputStream input = getClass().getResourceAsStream("/events/v1/%s.schema.json".formatted(name))) {
            if (input == null) {
                throw new IllegalStateException("Missing payment schema: " + name);
            }
            return factory.getSchema(input, config);
        } catch (IOException exception) {
            throw new IllegalStateException("Unable to load payment schema: " + name, exception);
        }
    }
}
