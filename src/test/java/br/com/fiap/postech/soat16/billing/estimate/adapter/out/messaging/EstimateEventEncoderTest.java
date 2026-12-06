package br.com.fiap.postech.soat16.billing.estimate.adapter.out.messaging;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Field;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.networknt.schema.JsonSchemaFactory;
import com.networknt.schema.SpecVersion;

import br.com.fiap.postech.soat16.billing.estimate.application.command.EstimateCreationFailureCommand;
import br.com.fiap.postech.soat16.billing.estimate.domain.model.Estimate;
import br.com.fiap.postech.soat16.billing.estimate.domain.model.EstimateItem;
import br.com.fiap.postech.soat16.billing.estimate.domain.model.EstimateItemType;

@DisplayName("EstimateEventEncoder — contratos publicados")
class EstimateEventEncoderTest {

    private EstimateEventEncoder encoder;
    private final ObjectMapper mapper = new ObjectMapper();

    @BeforeEach
    void setUp() {
        encoder = new EstimateEventEncoder();
        encoder.initialize();
    }

    @Test
    @DisplayName("serializa orçamento com snapshot e soma validada pelo schema")
    void encodesCreatedEvent() throws Exception {
        var serviceId = UUID.randomUUID();
        var partId = UUID.randomUUID();
        var estimate = Estimate.create(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), "customer@example.com",
                UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), List.of(
                        new EstimateItem(serviceId, EstimateItemType.SERVICE, "Revisão", 1, new BigDecimal("100.00")),
                        new EstimateItem(partId, EstimateItemType.PART, "Filtro", 2, new BigDecimal("12.50"))),
                OffsetDateTime.now());

        var event = mapper.readTree(encoder.encodeCreated(estimate, UUID.randomUUID()));

        assertEquals("estimate.created", event.path("type").asText());
        assertEquals("100.00", event.path("data").path("services").get(0).path("unitPrice").decimalValue()
                .setScale(2).toPlainString());
        assertEquals(0, new BigDecimal("125.00").compareTo(event.path("data").path("totalAmount").decimalValue()));
        assertEquals(2, event.path("data").path("parts").get(0).path("quantity").asInt());
    }

    @Test
    @DisplayName("serializa falha com a causa da abertura")
    void encodesFailedEvent() throws Exception {
        var failure = new EstimateCreationFailureCommand(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                UUID.randomUUID(), UUID.randomUUID(), "PART_NOT_FOUND", "Part not found");

        var event = mapper.readTree(encoder.encodeFailed(failure));

        assertEquals("estimate.creation-failed", event.path("type").asText());
        assertEquals(failure.causationId().toString(), event.path("causationId").asText());
        assertEquals("PART_NOT_FOUND", event.path("data").path("code").asText());
        assertTrue(event.path("occurredAt").isTextual());
    }

    @Test
    @DisplayName("serializa cancelamento com código, razão e evento causador")
    void encodesCancelledEvent() throws Exception {
        UUID eventId = UUID.randomUUID();
        UUID workOrderId = UUID.randomUUID();
        var event = mapper.readTree(encoder.encodeCancelled(eventId, UUID.randomUUID(), workOrderId,
                UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), "OUT_OF_STOCK", "No stock"));

        assertEquals("estimate.cancelled", event.path("type").asText());
        assertEquals("OUT_OF_STOCK", event.path("data").path("code").asText());
        assertEquals("No stock", event.path("data").path("reason").asText());
    }

    @Test
    @DisplayName("serializa peça sem vínculo de OS para iniciar saldo no Execution")
    void encodesPartCreatedEvent() throws Exception {
        UUID partId = UUID.randomUUID();
        var event = mapper.readTree(encoder.encodePartCreated(UUID.randomUUID(), partId, "Filtro", "UN"));

        assertEquals("part.created", event.path("type").asText());
        assertTrue(event.path("workOrderId").isNull());
        assertEquals(partId.toString(), event.path("data").path("partId").asText());
    }

    @Test
    @DisplayName("rejeita evento fora do schema e falha de serialização")
    void rejectsInvalidOutputAndSerializationFailure() throws Exception {
        setField("cancelledSchema", JsonSchemaFactory.getInstance(SpecVersion.VersionFlag.V202012)
                .getSchema("{\"type\":\"boolean\"}"));
        assertThrows(IllegalStateException.class, () -> encoder.encodeCancelled(UUID.randomUUID(), UUID.randomUUID(),
                UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), "NO_STOCK", "No stock"));

        setField("cancelledSchema", JsonSchemaFactory.getInstance(SpecVersion.VersionFlag.V202012)
                .getSchema("{\"type\":\"object\"}"));
        var failingMapper = new ObjectMapper() {
            @Override
            public String writeValueAsString(Object value) throws JsonProcessingException {
                throw new JsonProcessingException("serialization failed") { };
            }
        };
        setField("mapper", failingMapper);
        assertThrows(IllegalStateException.class, () -> encoder.encodeCancelled(UUID.randomUUID(), UUID.randomUUID(),
                UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), "NO_STOCK", "No stock"));
    }

    private void setField(String name, Object value) throws ReflectiveOperationException {
        Field field = EstimateEventEncoder.class.getDeclaredField(name);
        field.setAccessible(true);
        field.set(encoder, value);
    }
}
