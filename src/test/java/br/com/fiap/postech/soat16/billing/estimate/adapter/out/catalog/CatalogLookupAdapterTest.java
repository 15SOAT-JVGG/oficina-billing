package br.com.fiap.postech.soat16.billing.estimate.adapter.out.catalog;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import br.com.fiap.postech.soat16.billing.catalog.application.port.out.CatalogSnapshotPort;
import br.com.fiap.postech.soat16.billing.catalog.application.result.CatalogSnapshotResult;

import io.smallrye.mutiny.Uni;

@ExtendWith(MockitoExtension.class)
@DisplayName("CatalogLookupAdapter — fronteira com snapshot do catálogo")
class CatalogLookupAdapterTest {
    @Mock CatalogSnapshotPort catalog;

    @Test
    @DisplayName("converte snapshots encontrados de serviços e peças")
    void convertsFoundSnapshots() {
        UUID id = UUID.randomUUID();
        var snapshot = new CatalogSnapshotResult(id, "Filtro", new BigDecimal("12.50"), true);
        when(catalog.findServiceSnapshot(id)).thenReturn(Uni.createFrom().item(Optional.of(snapshot)));
        when(catalog.findPartSnapshot(id)).thenReturn(Uni.createFrom().item(Optional.of(snapshot)));
        var adapter = new CatalogLookupAdapter(catalog);

        var service = adapter.findService(id).await().indefinitely().orElseThrow();
        var part = adapter.findPart(id).await().indefinitely().orElseThrow();

        assertEquals(id, service.id());
        assertEquals("Filtro", service.name());
        assertEquals(new BigDecimal("12.50"), service.unitPrice());
        assertTrue(service.active());
        assertEquals(id, part.id());
        assertEquals("Filtro", part.name());
    }

    @Test
    @DisplayName("preserva referência ausente no catálogo")
    void preservesMissingSnapshot() {
        UUID id = UUID.randomUUID();
        when(catalog.findPartSnapshot(id)).thenReturn(Uni.createFrom().item(Optional.empty()));

        assertTrue(new CatalogLookupAdapter(catalog).findPart(id).await().indefinitely().isEmpty());
    }
}
