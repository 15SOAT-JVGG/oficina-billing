package br.com.fiap.postech.soat16.billing.estimate.adapter.out.persistence;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.UUID;

import org.hibernate.reactive.mutiny.Mutiny;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedStatic;

import com.fasterxml.jackson.databind.ObjectMapper;

import br.com.fiap.postech.soat16.billing.estimate.adapter.out.messaging.EstimateEventEncoder;

import io.quarkus.hibernate.reactive.panache.Panache;
import io.smallrye.mutiny.Uni;

@DisplayName("BillingEventJournalAdapter — outbox com Postgres")
class BillingEventJournalAdapterTest {
    private final ObjectMapper mapper = new ObjectMapper();
    private EstimateEventEncoder encoder;

    @BeforeEach
    void setUp() throws Exception {
        encoder = new EstimateEventEncoder();
        var initialize = EstimateEventEncoder.class.getDeclaredMethod("initialize");
        initialize.setAccessible(true);
        initialize.invoke(encoder);
    }

    @Test
    @DisplayName("registra part.created sem OS e agrupa pelo id da peça")
    void recordsPartCreated() throws Exception {
        UUID partId = UUID.randomUUID();
        var session = mock(Mutiny.Session.class);
        @SuppressWarnings("unchecked")
        var query = mock(Mutiny.Query.class);
        when(session.<Object>createNativeQuery(anyString())).thenReturn(query);
        when(query.setParameter(anyString(), any())).thenReturn(query);
        when(query.executeUpdate()).thenReturn(Uni.createFrom().item(1));

        try (MockedStatic<Panache> panache = mockStatic(Panache.class)) {
            panache.when(Panache::getSession).thenReturn(Uni.createFrom().item(session));
            new BillingEventJournalAdapter(encoder).publishCreated(partId, "Filtro", "UN").await().indefinitely();
        }

        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        verify(session).createNativeQuery(sql.capture());
        assertTrue(sql.getValue().contains("message_group_id"));
        verify(query).setParameter("groupId", partId.toString());
        ArgumentCaptor<String> payload = ArgumentCaptor.forClass(String.class);
        verify(query).setParameter(org.mockito.ArgumentMatchers.eq("payload"), payload.capture());
        var event = mapper.readTree(payload.getValue());
        assertTrue(event.path("workOrderId").isNull());
        assertTrue(event.path("data").path("partId").asText().equals(partId.toString()));
    }

    @Test
    @DisplayName("registra estimate.cancelled com grupo de OS e atributo de tracing")
    void recordsEstimateCancelled() throws Exception {
        UUID estimateId = UUID.randomUUID();
        UUID workOrderId = UUID.randomUUID();
        UUID sagaId = UUID.randomUUID();
        UUID correlationId = UUID.randomUUID();
        UUID causationId = UUID.randomUUID();
        var session = mock(Mutiny.Session.class);
        @SuppressWarnings("unchecked")
        var query = mock(Mutiny.Query.class);
        when(session.<Object>createNativeQuery(anyString())).thenReturn(query);
        when(query.setParameter(anyString(), any())).thenReturn(query);
        when(query.executeUpdate()).thenReturn(Uni.createFrom().item(1));

        try (MockedStatic<Panache> panache = mockStatic(Panache.class)) {
            panache.when(Panache::getSession).thenReturn(Uni.createFrom().item(session));
            new BillingEventJournalAdapter(encoder).recordCancelled(estimateId, workOrderId, sagaId, correlationId,
                    causationId, "OUT_OF_STOCK", "No stock", "traceparent-1").await().indefinitely();
        }

        verify(query).setParameter("groupId", workOrderId.toString());
        verify(query).setParameter("traceparent", "traceparent-1");
        ArgumentCaptor<String> payload = ArgumentCaptor.forClass(String.class);
        verify(query).setParameter(org.mockito.ArgumentMatchers.eq("payload"), payload.capture());
        var event = mapper.readTree(payload.getValue());
        assertTrue(event.path("type").asText().equals("estimate.cancelled"));
        assertTrue(event.path("data").path("estimateId").asText().equals(estimateId.toString()));
        assertTrue(event.path("data").path("reason").asText().equals("No stock"));
    }
}
