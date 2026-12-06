package br.com.fiap.postech.soat16.billing.estimate.adapter.out.messaging;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;

import jakarta.inject.Inject;

import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.networknt.schema.JsonSchemaFactory;
import com.networknt.schema.SpecVersion;

import br.com.fiap.postech.soat16.billing.shared.test.infrastructure.PostgresTestResource;

import io.quarkus.hibernate.reactive.panache.Panache;
import io.quarkus.test.common.QuarkusTestResource;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.vertx.VertxContextSupport;
import io.smallrye.mutiny.Uni;

@QuarkusTest
@QuarkusTestResource(PostgresTestResource.class)
class EstimateExpirationWorkerIT {
    private static final Instant NOW = Instant.parse("2026-12-06T15:00:00Z");

    @Inject ObjectMapper mapper;

    @Test
    void expiresOnlyDueEstimatesAndEmitsOneSchemaValidEventPerEstimate() throws Exception {
        UUID firstEstimate = seed(OffsetDateTime.parse("2026-12-05T15:00:00Z"));
        UUID secondEstimate = seed(OffsetDateTime.parse("2026-12-06T14:59:59Z"));
        UUID notYetDue = seed(OffsetDateTime.parse("2026-12-06T15:00:01Z"));

        var worker = new EstimateExpirationWorker(Clock.fixed(NOW, ZoneOffset.UTC));
        await(() -> worker.processNext());

        assertEquals(2L, scalar("SELECT count(*) FROM oficina_billing.estimate WHERE status='EXPIRED' "
                + "AND estimate_id IN ('" + firstEstimate + "','" + secondEstimate + "')"));
        assertEquals(1L, scalar("SELECT count(*) FROM oficina_billing.estimate WHERE estimate_id='" + notYetDue
                + "' AND status='WAITING_APPROVAL'"));
        assertEquals(2L, scalar("SELECT count(*) FROM oficina_billing.billing_event_outbox "
                + "WHERE event_type='estimate.expired' AND work_order_id IN (SELECT work_order_id "
                + "FROM oficina_billing.estimate WHERE estimate_id IN ('" + firstEstimate + "','" + secondEstimate
                + "','" + notYetDue + "'))"));

        List<?> payloads = rows("SELECT payload::text FROM oficina_billing.billing_event_outbox "
                + "WHERE event_type='estimate.expired' ORDER BY sequence_id");
        var schema = JsonSchemaFactory.getInstance(SpecVersion.VersionFlag.V202012)
                .getSchema(Files.readString(Path.of("docs/events/v1/estimate-expired.schema.json")));
        for (Object raw : payloads) {
            var event = mapper.readTree(raw.toString());
            assertTrue(event.isObject(), event.toString());
            assertTrue(schema.validate(event).isEmpty(), () -> schema.validate(event).toString());
            UUID estimateId = UUID.fromString(event.path("data").path("estimateId").asText());
            assertTrue(estimateId.equals(firstEstimate) || estimateId.equals(secondEstimate));
            assertEquals(scalarText("SELECT sent_event_id FROM oficina_billing.estimate WHERE estimate_id='"
                    + estimateId + "'"), event.path("causationId").asText());
            assertEquals("estimate.expired", event.path("type").asText());
        }

        await(() -> worker.processNext());
        assertEquals(2L, scalar("SELECT count(*) FROM oficina_billing.billing_event_outbox "
                + "WHERE event_type='estimate.expired' AND work_order_id IN (SELECT work_order_id "
                + "FROM oficina_billing.estimate WHERE estimate_id IN ('" + firstEstimate + "','" + secondEstimate
                + "','" + notYetDue + "'))"));
    }

    private UUID seed(OffsetDateTime expiresAt) {
        UUID estimateId = UUID.randomUUID();
        UUID workOrderId = UUID.randomUUID();
        await(() -> Panache.withTransaction(() -> Panache.getSession().flatMap(session ->
                session.createNativeQuery("""
                INSERT INTO oficina_billing.estimate
                  (estimate_id, work_order_id, opening_event_id, saga_id, correlation_id, total_amount, created_at,
                   status, sent_event_id, decision_expires_at)
                VALUES (CAST(:id AS uuid), CAST(:work AS uuid), CAST(:opening AS uuid), CAST(:saga AS uuid),
                        CAST(:correlation AS uuid), 10, :created, 'WAITING_APPROVAL', CAST(:sent AS uuid), :expires)
                """).setParameter("id", estimateId.toString()).setParameter("work", workOrderId.toString())
                .setParameter("opening", UUID.randomUUID().toString()).setParameter("saga", UUID.randomUUID().toString())
                .setParameter("correlation", UUID.randomUUID().toString())
                .setParameter("created", NOW.atOffset(ZoneOffset.UTC))
                .setParameter("sent", UUID.randomUUID().toString()).setParameter("expires", expiresAt).executeUpdate()
                .replaceWith(estimateId))));
        return estimateId;
    }

    private static long scalar(String sql) {
        return ((Number) await(() -> Panache.withSession(() -> Panache.getSession().flatMap(session ->
                session.createNativeQuery(sql).getSingleResult())))).longValue();
    }

    private static String scalarText(String sql) {
        return await(() -> Panache.withSession(() -> Panache.getSession().flatMap(session ->
                session.createNativeQuery(sql).getSingleResult()))).toString();
    }

    private static List<?> rows(String sql) {
        return await(() -> Panache.withSession(() -> Panache.getSession().flatMap(session ->
                session.createNativeQuery(sql).getResultList())));
    }

    private static <T> T await(Supplier<Uni<T>> action) {
        try { return VertxContextSupport.subscribeAndAwait(action::get); }
        catch (Throwable error) { throw new IllegalStateException(error); }
    }
}
