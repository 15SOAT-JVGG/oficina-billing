package br.com.fiap.postech.soat16.billing.shared.test.infrastructure;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Set;
import java.util.UUID;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.networknt.schema.JsonSchemaFactory;
import com.networknt.schema.SchemaValidatorsConfig;
import com.networknt.schema.SpecVersion;
import com.networknt.schema.ValidationMessage;

import br.com.fiap.postech.soat16.billing.shared.adapter.JsonSchemaResourceLoader;

import io.quarkus.hibernate.reactive.panache.Panache;
import io.quarkus.vertx.VertxContextSupport;

/** Confere o corpo que o OutboxPublisher envia ao SNS, lido da outbox do mesmo modo que ele. */
public final class OutboxEventContract {
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private OutboxEventContract() { }

    public static void assertPublishable(UUID workOrderId, String eventType) {
        JsonNode payload = read(workOrderId, eventType);
        assertTrue(payload.isObject(), () -> eventType + " deve ser um objeto JSON, mas foi " + payload.getNodeType());
        var config = new SchemaValidatorsConfig();
        config.setFormatAssertionsEnabled(true);
        Set<ValidationMessage> violations = JsonSchemaResourceLoader.load(OutboxEventContract.class,
                JsonSchemaFactory.getInstance(SpecVersion.VersionFlag.V202012), config,
                eventType.replace('.', '-'), "outbox").validate(payload);
        assertEquals(Set.of(), violations);
    }

    private static JsonNode read(UUID workOrderId, String eventType) {
        try {
            String body = VertxContextSupport.subscribeAndAwait(() -> Panache.withSession(() -> Panache.getSession()
                    .flatMap(session -> session.createNativeQuery("""
                            SELECT CAST(payload AS text) FROM oficina_billing.billing_event_outbox
                            WHERE work_order_id = :workOrderId AND event_type = :eventType
                            """, String.class).setParameter("workOrderId", workOrderId)
                            .setParameter("eventType", eventType).getSingleResult())));
            return MAPPER.readTree(body);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Payload inválido na outbox: " + eventType, exception);
        } catch (Throwable failure) {
            throw new IllegalStateException(failure);
        }
    }
}
