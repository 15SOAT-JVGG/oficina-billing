package br.com.fiap.postech.soat16.billing.catalog.adapter.out.persistence;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import br.com.fiap.postech.soat16.billing.catalog.adapter.out.persistence.entity.PartJpaEntity;
import br.com.fiap.postech.soat16.billing.catalog.domain.model.Part;
import br.com.fiap.postech.soat16.billing.catalog.domain.model.PartType;

import io.smallrye.mutiny.Uni;

@DisplayName("PartRepository — mapeamento da porta de persistência")
class PartRepositoryTest {
    @Test
    @DisplayName("mapeia listagem e busca por id")
    void mapsReads() {
        var entity = entity(UUID.randomUUID(), "Filtro", PartType.PART);
        var repository = new StubRepository(List.of(entity), entity, true);

        assertEquals("Filtro", repository.listAllParts().await().indefinitely().getFirst().getName());
        assertEquals(entity.getId(), repository.findPartById(entity.getId()).await().indefinitely().getId());
    }

    @Test
    @DisplayName("persiste peça nova e devolve identidade gerada")
    void persistsNewPart() {
        UUID generatedId = UUID.randomUUID();
        var repository = new StubRepository(List.of(), entity(generatedId, "Filtro", PartType.PART), true);
        Part result = repository.save(Part.register("Filtro", null, new BigDecimal("12.50"), "UN", null))
                .await().indefinitely();

        assertEquals(generatedId, result.getId());
        assertEquals("Filtro", result.getName());
    }

    @Test
    @DisplayName("atualiza peça existente sem recriar quando encontrada")
    void updatesExistingPart() {
        UUID id = UUID.randomUUID();
        var entity = entity(id, "Nome antigo", PartType.PART);
        var repository = new StubRepository(List.of(), entity, true);
        Part updated = Part.restore(id, "Nome novo", "desc", new BigDecimal("20.00"), "UN",
                PartType.SUPPLY, null, null, null, null);

        Part result = repository.save(updated).await().indefinitely();

        assertEquals("Nome novo", result.getName());
        assertEquals(PartType.SUPPLY, result.getPartType());
    }

    @Test
    @DisplayName("propaga ausência de peça e resultado de delete")
    void preservesMissingAndDeleteResults() {
        var repository = new StubRepository(List.of(), null, false);
        assertNull(repository.save(Part.restore(UUID.randomUUID(), "Filtro", null, new BigDecimal("12.50"), "UN",
                PartType.PART, null, null, null, null)).await().indefinitely());
        assertEquals(false, repository.deletePartById(UUID.randomUUID()).await().indefinitely());
    }

    private static PartJpaEntity entity(UUID id, String name, PartType type) {
        PartJpaEntity entity = new PartJpaEntity();
        entity.setId(id);
        entity.setName(name);
        entity.setUnitPrice(new BigDecimal("12.50"));
        entity.setUnit("UN");
        entity.setPartType(type);
        return entity;
    }

    private static class StubRepository extends PartRepository {
        private final List<PartJpaEntity> entities;
        private final PartJpaEntity found;
        private final boolean deleted;

        StubRepository(List<PartJpaEntity> entities, PartJpaEntity found, boolean deleted) {
            this.entities = entities;
            this.found = found;
            this.deleted = deleted;
        }

        @Override public Uni<List<PartJpaEntity>> listAll() { return Uni.createFrom().item(entities); }
        @Override public Uni<PartJpaEntity> findById(UUID id) {
            return found == null ? Uni.createFrom().nullItem() : Uni.createFrom().item(found);
        }
        @Override public Uni<PartJpaEntity> persist(PartJpaEntity entity) {
            if (entity.getId() == null && found != null) {
                entity.setId(found.getId());
            }
            return Uni.createFrom().item(entity);
        }
        @Override public Uni<Boolean> deleteById(UUID id) { return Uni.createFrom().item(deleted); }
    }
}
