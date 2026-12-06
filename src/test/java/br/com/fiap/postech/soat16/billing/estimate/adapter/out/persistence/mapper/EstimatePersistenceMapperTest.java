package br.com.fiap.postech.soat16.billing.estimate.adapter.out.persistence.mapper;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import br.com.fiap.postech.soat16.billing.estimate.domain.model.Estimate;
import br.com.fiap.postech.soat16.billing.estimate.domain.model.EstimateItem;
import br.com.fiap.postech.soat16.billing.estimate.domain.model.EstimateItemType;

@DisplayName("EstimatePersistenceMapper — snapshot para Postgres")
class EstimatePersistenceMapperTest {
    @Test
    @DisplayName("mapeia identidade, estado e itens imutáveis do estimate")
    void mapsEstimateAndItems() {
        UUID estimateId = UUID.randomUUID();
        UUID workOrderId = UUID.randomUUID();
        UUID serviceId = UUID.randomUUID();
        UUID partId = UUID.randomUUID();
        OffsetDateTime createdAt = OffsetDateTime.now();
        Estimate estimate = Estimate.create(estimateId, workOrderId, UUID.randomUUID(), "customer@example.com",
                UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), List.of(
                        new EstimateItem(serviceId, EstimateItemType.SERVICE, "Revisão", 1,
                                new BigDecimal("100.00")),
                        new EstimateItem(partId, EstimateItemType.PART, "Filtro", 2,
                                new BigDecimal("12.50"))), createdAt);

        var entity = EstimatePersistenceMapper.toJpaEntity(estimate);

        assertEquals(estimateId, entity.getId());
        assertEquals(workOrderId, entity.getWorkOrderId());
        assertEquals("PENDING_RESERVATION", entity.getStatus());
        assertEquals(estimate.getTotalAmount(), entity.getTotalAmount());
        assertEquals(createdAt, entity.getCreatedAt());
        assertEquals(2, entity.getItems().size());
        assertNotNull(entity.getItems().get(0).getId());
        assertEquals(entity, entity.getItems().get(0).getEstimate());
        assertEquals(EstimateItemType.SERVICE, entity.getItems().get(0).getItemType());
        assertEquals(serviceId, entity.getItems().get(0).getCatalogItemId());
        assertEquals("Revisão", entity.getItems().get(0).getName());
        assertEquals(1, entity.getItems().get(0).getQuantity());
        assertEquals(new BigDecimal("100.00"), entity.getItems().get(0).getUnitPrice());
        assertEquals(EstimateItemType.PART, entity.getItems().get(1).getItemType());
        assertEquals(partId, entity.getItems().get(1).getCatalogItemId());
        assertEquals("Filtro", entity.getItems().get(1).getName());
        assertEquals(2, entity.getItems().get(1).getQuantity());
        assertEquals(new BigDecimal("12.50"), entity.getItems().get(1).getUnitPrice());
    }
}
