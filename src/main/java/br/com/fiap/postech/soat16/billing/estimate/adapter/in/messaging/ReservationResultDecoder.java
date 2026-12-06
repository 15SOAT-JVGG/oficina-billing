package br.com.fiap.postech.soat16.billing.estimate.adapter.in.messaging;

import java.io.IOException;
import java.io.InputStream;
import java.util.Map;
import java.util.UUID;

import jakarta.annotation.PostConstruct;
import jakarta.enterprise.context.ApplicationScoped;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.networknt.schema.JsonSchema;
import com.networknt.schema.JsonSchemaFactory;
import com.networknt.schema.SchemaValidatorsConfig;
import com.networknt.schema.SpecVersion;

import br.com.fiap.postech.soat16.billing.estimate.application.command.ProcessReservationResultCommand;

@ApplicationScoped
public class ReservationResultDecoder {
    private final ObjectMapper mapper = new ObjectMapper();
    private Map<String, JsonSchema> schemas;

    @PostConstruct
    void init() {
        var config = new SchemaValidatorsConfig();
        config.setFormatAssertionsEnabled(true);
        var factory = JsonSchemaFactory.getInstance(SpecVersion.VersionFlag.V202012);
        schemas = Map.of("parts.reserved", load(factory, config, "parts-reserved"),
                "parts.reservation-failed", load(factory, config, "parts-reservation-failed"));
    }

    public ProcessReservationResultCommand decode(String body, String traceparent) {
        try {
            JsonNode root = mapper.readTree(body);
            if (root == null) {
                throw new IllegalArgumentException("Invalid Execution reservation event");
            }
            String type = root.path("type").asText();
            JsonSchema schema = schemas.get(type);
            if (schema == null || !schema.validate(root).isEmpty()) {
                throw new IllegalArgumentException("Invalid Execution reservation event");
            }
            JsonNode data = root.path("data");
            return new ProcessReservationResultCommand(uuid(root, "eventId"), type, uuid(data, "estimateId"),
                    uuid(data, "reservationId"), uuid(root, "workOrderId"), uuid(root, "sagaId"),
                    uuid(root, "correlationId"), data.path("code").asText(null), data.path("message").asText(null),
                    traceparent);
        } catch (IOException exception) {
            throw new IllegalArgumentException("Invalid reservation event JSON", exception);
        }
    }

    private JsonSchema load(JsonSchemaFactory factory, SchemaValidatorsConfig config, String name) {
        try (InputStream input = getClass().getResourceAsStream("/events/v1/%s.schema.json".formatted(name))) {
            if (input == null) {
                throw new IllegalStateException("Missing event schema: " + name);
            }
            return factory.getSchema(input, config);
        } catch (IOException exception) {
            throw new IllegalStateException("Unable to load schema: " + name, exception);
        }
    }

    private UUID uuid(JsonNode node, String key) {
        return UUID.fromString(node.path(key).asText());
    }
}
