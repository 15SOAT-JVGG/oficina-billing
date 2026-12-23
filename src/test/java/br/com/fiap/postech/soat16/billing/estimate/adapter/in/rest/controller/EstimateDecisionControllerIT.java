package br.com.fiap.postech.soat16.billing.estimate.adapter.in.rest.controller;

import static io.restassured.RestAssured.given;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.time.OffsetDateTime;
import java.util.UUID;
import java.util.function.Supplier;

import jakarta.inject.Inject;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import br.com.fiap.postech.soat16.billing.estimate.adapter.out.security.DecisionTokenSignerAdapter;
import br.com.fiap.postech.soat16.billing.shared.test.infrastructure.DecisionTokenSecretTestResource;
import br.com.fiap.postech.soat16.billing.shared.test.infrastructure.JwtKeyPairTestResource;
import br.com.fiap.postech.soat16.billing.shared.test.infrastructure.OutboxEventContract;
import br.com.fiap.postech.soat16.billing.shared.test.infrastructure.PostgresTestResource;

import io.quarkus.hibernate.reactive.panache.Panache;
import io.quarkus.test.common.QuarkusTestResource;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.vertx.VertxContextSupport;
import io.restassured.http.ContentType;
import io.smallrye.jwt.build.Jwt;

@QuarkusTest
@QuarkusTestResource(PostgresTestResource.class)
@QuarkusTestResource(JwtKeyPairTestResource.class)
@QuarkusTestResource(DecisionTokenSecretTestResource.class)
class EstimateDecisionControllerIT {
    @Inject DecisionTokenSignerAdapter signer;

    @Test
    void signedLinkIsSingleUseAndOppositeDecisionConflicts() {
        Seed seed = seedEstimate(UUID.randomUUID());
        String approve = signer.issue(seed.approveToken, "APPROVE");
        String reject = signer.issue(seed.rejectToken, "REJECT");
        given().contentType(ContentType.JSON).post("/v1/public/work-orders/estimate-decisions/forged")
                .then().statusCode(400);
        given().post("/v1/public/work-orders/estimate-decisions/" + approve).then().statusCode(204);
        given().post("/v1/public/work-orders/estimate-decisions/" + approve).then().statusCode(410);
        given().post("/v1/public/work-orders/estimate-decisions/" + reject).then().statusCode(409);
        assertEquals(1, scalar("SELECT count(*) FROM oficina_billing.billing_event_outbox WHERE work_order_id='"
                + seed.workOrderId + "' AND event_type='estimate.approved'"));
        OutboxEventContract.assertPublishable(seed.workOrderId, "estimate.approved");
    }

    @Test
    @DisplayName("Recusa do orçamento publica evento conforme o contrato")
    void rejectionPublishesContractCompliantEvent() {
        Seed seed = seedEstimate(UUID.randomUUID());
        given().post("/v1/public/work-orders/estimate-decisions/" + signer.issue(seed.rejectToken, "REJECT"))
                .then().statusCode(204);
        OutboxEventContract.assertPublishable(seed.workOrderId, "estimate.rejected");
    }

    @Test
    void customerRouteRequiresOwnershipAndAuthenticatedCustomerRole() {
        UUID customerId = UUID.randomUUID();
        Seed seed = seedEstimate(customerId);
        given().auth().oauth2(customerToken(UUID.randomUUID())).patch("/v1/me/work-orders/" + seed.workOrderId
                + "/estimate/" + seed.estimateId + "/approve").then().statusCode(404);
        given().auth().oauth2(customerToken(customerId)).patch("/v1/me/work-orders/" + seed.workOrderId
                + "/estimate/" + seed.estimateId + "/approve").then().statusCode(204);
    }

    private Seed seedEstimate(UUID customerId) {
        UUID estimate = UUID.randomUUID();
        UUID workOrder = UUID.randomUUID();
        UUID saga = UUID.randomUUID();
        UUID correlation = UUID.randomUUID();
        UUID opening = UUID.randomUUID();
        UUID sent = UUID.randomUUID();
        UUID approve = UUID.randomUUID();
        UUID reject = UUID.randomUUID();
        OffsetDateTime now = OffsetDateTime.now();
        return await(() -> Panache.withTransaction(() -> Panache.getSession().flatMap(session -> session.createNativeQuery("""
                INSERT INTO oficina_billing.estimate
                (estimate_id, work_order_id, customer_id, customer_email, opening_event_id, saga_id, correlation_id,
                 total_amount, created_at, status, sent_event_id, decision_expires_at)
                VALUES (:id, :work, :customer, 'customer@example.test', :opening, :saga, :corr,
                        10, :now, 'WAITING_APPROVAL', :sent, :expires)
                """).setParameter("id", estimate).setParameter("work", workOrder).setParameter("customer", customerId)
                .setParameter("opening", opening).setParameter("saga", saga).setParameter("corr", correlation)
                .setParameter("now", now).setParameter("sent", sent).setParameter("expires", now.plusDays(7))
                .executeUpdate().flatMap(ignored -> session.createNativeQuery("""
                INSERT INTO oficina_billing.estimate_decision_token (token_id, estimate_id, action, issued_at, expires_at)
                VALUES (:approve, :id, 'APPROVE', :now, :expires), (:reject, :id, 'REJECT', :now, :expires)
                """).setParameter("approve", approve).setParameter("reject", reject).setParameter("id", estimate)
                .setParameter("now", now).setParameter("expires", now.plusDays(7)).executeUpdate().replaceWith(new Seed(
                        estimate, workOrder, approve, reject))))));
    }

    private static String customerToken(UUID subject) {
        return Jwt.issuer(JwtKeyPairTestResource.ISSUER).subject(subject.toString()).groups("CUSTOMER")
                .expiresIn(java.time.Duration.ofHours(1)).sign();
    }

    private static long scalar(String sql) {
        Object result = await(() -> Panache.withSession(() -> Panache.getSession().flatMap(session ->
                session.createNativeQuery(sql).getSingleResult())));
        return ((Number) result).longValue();
    }
    private static <T> T await(Supplier<io.smallrye.mutiny.Uni<T>> action) {
        try { return VertxContextSupport.subscribeAndAwait(action::get); }
        catch (Throwable exception) { throw new IllegalStateException(exception); }
    }
    private record Seed(UUID estimateId, UUID workOrderId, UUID approveToken, UUID rejectToken) { }
}
