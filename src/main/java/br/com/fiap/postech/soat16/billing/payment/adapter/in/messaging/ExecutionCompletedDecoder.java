package br.com.fiap.postech.soat16.billing.payment.adapter.in.messaging;

import java.io.IOException;
import java.io.InputStream;
import java.time.OffsetDateTime;
import java.util.UUID;

import jakarta.annotation.PostConstruct;
import jakarta.enterprise.context.ApplicationScoped;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.networknt.schema.JsonSchema;
import com.networknt.schema.JsonSchemaFactory;
import com.networknt.schema.SchemaValidatorsConfig;
import com.networknt.schema.SpecVersion;

import br.com.fiap.postech.soat16.billing.payment.application.command.ExecutionCompletedCommand;

@ApplicationScoped
public class ExecutionCompletedDecoder {
    private final ObjectMapper mapper = new ObjectMapper();
    private JsonSchema schema;

    @PostConstruct
    void initialize() {
        var config = new SchemaValidatorsConfig();
        config.setFormatAssertionsEnabled(true);
        try (InputStream input = getClass().getResourceAsStream("/events/v1/execution-completed.schema.json")) {
            if (input == null) {
                throw new IllegalStateException("Missing execution.completed v1 schema");
            }
            schema = JsonSchemaFactory.getInstance(SpecVersion.VersionFlag.V202012).getSchema(input, config);
        } catch (IOException exception) {
            throw new IllegalStateException("Unable to load execution.completed v1 schema", exception);
        }
    }

    public ExecutionCompletedCommand decode(String body, String traceparent) {
        try {
            JsonNode root = mapper.readTree(body);
            if (root == null || !schema.validate(root).isEmpty()) {
                throw new IllegalArgumentException("Event does not match execution.completed v1 schema");
            }
            JsonNode data = root.path("data");
            var finalAmount = data.has("finalAmount") ? data.path("finalAmount").decimalValue() : null;
            return new ExecutionCompletedCommand(uuid(root, "eventId"), uuid(root, "workOrderId"),
                    uuid(data, "estimateId"), uuid(root, "sagaId"), uuid(root, "correlationId"),
                    uuid(root, "causationId"), OffsetDateTime.parse(root.path("occurredAt").asText()),
                    finalAmount, traceparent);
        } catch (IOException exception) {
            throw new IllegalArgumentException("Invalid execution.completed event JSON", exception);
        }
    }

    private UUID uuid(JsonNode node, String key) {
        return UUID.fromString(node.path(key).asText());
    }
}
