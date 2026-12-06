package br.com.fiap.postech.soat16.billing.estimate.adapter.out.persistence;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import org.hibernate.reactive.mutiny.Mutiny;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import com.fasterxml.jackson.databind.ObjectMapper;

import io.quarkus.hibernate.reactive.panache.Panache;
import io.smallrye.mutiny.Uni;

class EstimateDecisionRepositoryTest {
    @Test
    void returnsBadRequestWhenTokenDoesNotExistOrHasOppositeAction() {
        assertEquals(400, decideByToken(List.of(), "APPROVE").await().indefinitely());
        Object[] row = row("REJECT", null, OffsetDateTime.now().plusDays(1), "WAITING_APPROVAL");
        assertEquals(400, decideByToken(List.<Object[]>of(row), "APPROVE").await().indefinitely());
    }

    @Test
    void rejectsConsumedExpiredAndAlreadyDecidedTokens() {
        Object[] consumed = row("APPROVE", OffsetDateTime.now(), OffsetDateTime.now().plusDays(1), "WAITING_APPROVAL");
        assertEquals(410, decideByToken(List.<Object[]>of(consumed), "APPROVE").await().indefinitely());
        Object[] expired = row("APPROVE", null, OffsetDateTime.now().minusSeconds(1), "WAITING_APPROVAL");
        assertEquals(410, decideByToken(List.<Object[]>of(expired), "APPROVE").await().indefinitely());
        Object[] decided = row("APPROVE", null, OffsetDateTime.now().plusDays(1), "APPROVED");
        assertEquals(409, decideByToken(List.<Object[]>of(decided), "APPROVE").await().indefinitely());
    }

    @Test
    void savesDecisionConsumesLinkAndPersistsOutboxAtomically() {
        Object[] row = row("APPROVE", null, OffsetDateTime.now().plusDays(1), "WAITING_APPROVAL");
        Mutiny.Session session = mock(Mutiny.Session.class);
        Mutiny.Query<Object[]> select = mock(Mutiny.Query.class);
        Mutiny.Query<Integer> update = mock(Mutiny.Query.class);
        Mutiny.Query<Integer> consume = mock(Mutiny.Query.class);
        Mutiny.Query<Integer> outbox = mock(Mutiny.Query.class);
        when(session.createNativeQuery(anyString(), eq(Object[].class))).thenReturn(select);
        when(select.setParameter(anyString(), any())).thenReturn(select);
        when(select.getResultList()).thenReturn(Uni.createFrom().item(List.<Object[]>of(row)));
        doReturn(update, consume, outbox).when(session).createNativeQuery(anyString());
        when(update.setParameter(anyString(), any())).thenReturn(update);
        when(update.executeUpdate()).thenReturn(Uni.createFrom().item(1));
        when(consume.setParameter(anyString(), any())).thenReturn(consume);
        when(consume.executeUpdate()).thenReturn(Uni.createFrom().item(1));
        when(outbox.setParameter(anyString(), any())).thenReturn(outbox);
        when(outbox.executeUpdate()).thenReturn(Uni.createFrom().item(1));

        try (MockedStatic<Panache> panache = mockStatic(Panache.class)) {
            panache.when(Panache::getSession).thenReturn(Uni.createFrom().item(session));
            var repository = new EstimateDecisionRepository(new ObjectMapper());
            assertEquals(204, repository.decideByToken(UUID.randomUUID(), "APPROVE").await().indefinitely());
        }
    }

    @Test
    void returnsNotFoundWhenEstimateIsNotOwnedByCustomer() {
        Mutiny.Session session = mock(Mutiny.Session.class);
        Mutiny.Query<Object[]> query = mock(Mutiny.Query.class);
        when(session.createNativeQuery(anyString(), eq(Object[].class))).thenReturn(query);
        when(query.setParameter(anyString(), any())).thenReturn(query);
        when(query.getResultList()).thenReturn(Uni.createFrom().item(List.of()));

        try (MockedStatic<Panache> panache = mockStatic(Panache.class)) {
            panache.when(Panache::getSession).thenReturn(Uni.createFrom().item(session));
            var repository = new EstimateDecisionRepository(new ObjectMapper());
            assertEquals(404, repository.decide(UUID.randomUUID(), UUID.randomUUID(), "APPROVE", UUID.randomUUID())
                    .await().indefinitely());
        }
    }

    private Uni<Integer> decideByToken(List<Object[]> rows, String action) {
        Mutiny.Session session = mock(Mutiny.Session.class);
        Mutiny.Query<Object[]> query = mock(Mutiny.Query.class);
        when(session.createNativeQuery(anyString(), eq(Object[].class))).thenReturn(query);
        when(query.setParameter(anyString(), any())).thenReturn(query);
        when(query.getResultList()).thenReturn(Uni.createFrom().item(rows));
        try (MockedStatic<Panache> panache = mockStatic(Panache.class)) {
            panache.when(Panache::getSession).thenReturn(Uni.createFrom().item(session));
            return new EstimateDecisionRepository(new ObjectMapper()).decideByToken(UUID.randomUUID(), action);
        }
    }

    private Object[] row(String action, OffsetDateTime consumedAt, OffsetDateTime expiresAt, String status) {
        return new Object[] { UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                UUID.randomUUID(), action, expiresAt, consumedAt, status };
    }
}
