package br.com.fiap.postech.soat16.billing.payment.adapter.in.messaging;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;
import java.util.function.Supplier;

import jakarta.inject.Inject;

import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import br.com.fiap.postech.soat16.billing.estimate.adapter.out.messaging.OutboxPublisher;
import br.com.fiap.postech.soat16.billing.payment.adapter.out.messaging.ChargeEmailWorker;
import br.com.fiap.postech.soat16.billing.payment.adapter.out.payment.PaymentGatewayWorker;
import br.com.fiap.postech.soat16.billing.payment.application.PaymentService;
import br.com.fiap.postech.soat16.billing.payment.application.command.PendingChargeCommand;
import br.com.fiap.postech.soat16.billing.shared.test.infrastructure.LocalStackEventResource;
import br.com.fiap.postech.soat16.billing.shared.test.infrastructure.PostgresTestResource;

import io.quarkus.hibernate.reactive.panache.Panache;
import io.quarkus.mailer.Mail;
import io.quarkus.mailer.MockMailbox;
import io.quarkus.test.common.QuarkusTestResource;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.TestProfile;
import io.quarkus.vertx.VertxContextSupport;
import io.smallrye.mutiny.Uni;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.sns.SnsClient;
import software.amazon.awssdk.services.sns.model.PublishRequest;
import software.amazon.awssdk.services.sqs.SqsClient;
import software.amazon.awssdk.services.sqs.model.Message;
import software.amazon.awssdk.services.sqs.model.ReceiveMessageRequest;

@QuarkusTest
@TestProfile(PaymentWorkflowTestProfile.class)
@QuarkusTestResource(PostgresTestResource.class)
@QuarkusTestResource(LocalStackEventResource.class)
@DisplayName("PaymentWorkflow — integração de cobrança e pagamento")
class PaymentWorkflowIT {
    private static final ObjectMapper MAPPER = new ObjectMapper();

    @Inject PaymentService payments;
    @Inject ExecutionCompletedDecoder decoder;
    @Inject ExecutionCompletedSqsConsumer consumer;
    @Inject OutboxPublisher publisher;
    @Inject PaymentGatewayWorker gatewayWorker;
    @Inject ChargeEmailWorker chargeEmailWorker;
    @Inject MockMailbox mailbox;

    @ConfigProperty(name = "test.events.os-queue-url")
    String osQueueUrl;

    @ConfigProperty(name = "test.events.execution-topic-arn")
    String executionTopicArn;

    @ConfigProperty(name = "app.events.aws.endpoint")
    String endpoint;

    @Test
    @DisplayName("deduplica execução, persiste antes do gateway e libera evento apenas após aprovação")
    void createsChargeAndConfirmsPaymentIdempotently() throws Exception {
        UUID estimateId = UUID.randomUUID();
        UUID workOrderId = UUID.randomUUID();
        UUID customerId = UUID.randomUUID();
        UUID sagaId = UUID.randomUUID();
        UUID correlationId = UUID.randomUUID();
        UUID executionEventId = UUID.randomUUID();
        seedApprovedEstimate(estimateId, workOrderId, customerId, sagaId, correlationId);
        drainOsQueue();

        String payload = executionCompleted(executionEventId, estimateId, workOrderId, sagaId, correlationId);
        var command = decoder.decode(payload, "00-test-trace");
        publishExecutionEvent(payload, executionEventId, workOrderId);
        await(consumer::pollOnce);
        assertFalse(await(() -> consumer.processEvent(payload, "00-test-trace")));
        assertFalse(await(() -> payments.processExecutionCompleted(command)));
        assertThrows(IllegalStateException.class, () -> await(() ->
                consumer.processEvent("{\"type\":\"work-order.opened\"}", "00-test-trace")));
        assertThrows(IllegalStateException.class, () -> await(() -> consumer.processEvent("not-json", null)));
        await(consumer::scheduledPoll);

        PendingChargeCommand charge = await(() -> payments.findCustomerCharge(workOrderId, customerId));
        assertNotNull(charge);
        assertEquals(new BigDecimal("125.50"), charge.amount());
        assertEquals("BRL", charge.currency());
        assertEquals(1, countCharges(workOrderId));
        assertEquals("PENDING", chargeStatus(charge.id()));
        assertEquals("PENDING", chargeEmailStatus(charge.id()));

        await(chargeEmailWorker::processNext);
        assertEquals("PENDING", chargeEmailStatus(charge.id()), "sem QR ainda não há o que enviar");
        await(gatewayWorker::processNextBatch);
        await(chargeEmailWorker::processNext);
        assertEquals("SENT", chargeEmailStatus(charge.id()));
        Mail email = mailbox.getMailsSentTo("customer@example.invalid").getFirst();
        assertEquals("Cobrança da ordem de serviço", email.getSubject());
        assertTrue(email.getText().contains("R$ 125.50 está disponível."));
        assertTrue(email.getText().contains("fake-qr-" + charge.id()));
        assertTrue(email.getText().contains("Identificação da cobrança: " + charge.id()));
        assertEquals(1, email.getTo().size());

        assertTrue(await(publisher::publishNext));
        JsonNode issued = receiveEvent("billing.charge-issued");
        assertEquals(estimateId.toString(), issued.path("data").path("estimateId").asText());
        assertEquals(charge.id().toString(), issued.path("data").path("chargeId").asText());

        assertTrue(await(publisher::publishNext));
        JsonNode confirmed = receiveEvent("payment.confirmed");
        assertEquals(issued.path("eventId").asText(), confirmed.path("causationId").asText());
        assertEquals(charge.id().toString(), confirmed.path("data").path("chargeId").asText());
        assertEquals("PAID", chargeStatus(charge.id()));
    }

    private void seedApprovedEstimate(UUID estimateId, UUID workOrderId, UUID customerId,
            UUID sagaId, UUID correlationId) {
        inTransaction(() -> Panache.getSession().flatMap(session -> session.createNativeQuery("""
                INSERT INTO oficina_billing.estimate
                    (estimate_id, work_order_id, customer_id, customer_email, opening_event_id, saga_id,
                     correlation_id, total_amount, created_at, status, decision)
                VALUES (:estimate, :work, :customer, 'customer@example.invalid', :event, :saga,
                        :correlation, 125.50, :created, 'APPROVED', 'APPROVED')
                """).setParameter("estimate", estimateId).setParameter("work", workOrderId)
                .setParameter("customer", customerId).setParameter("event", UUID.randomUUID())
                .setParameter("saga", sagaId).setParameter("correlation", correlationId)
                .setParameter("created", OffsetDateTime.now()).executeUpdate().replaceWithVoid()));
    }

    private String executionCompleted(UUID eventId, UUID estimateId, UUID workOrderId,
            UUID sagaId, UUID correlationId) throws Exception {
        var root = MAPPER.createObjectNode();
        root.put("eventId", eventId.toString());
        root.put("type", "execution.completed");
        root.put("version", 1);
        root.put("sagaId", sagaId.toString());
        root.put("correlationId", correlationId.toString());
        root.put("causationId", UUID.randomUUID().toString());
        root.put("workOrderId", workOrderId.toString());
        root.put("occurredAt", OffsetDateTime.now().toString());
        root.putObject("data").put("estimateId", estimateId.toString());
        return MAPPER.writeValueAsString(root);
    }

    private long countCharges(UUID workOrderId) {
        return inTransaction(() -> Panache.getSession().flatMap(session -> session.createNativeQuery("""
                SELECT count(*) FROM oficina_billing.payment_charge WHERE work_order_id=:work
                """).setParameter("work", workOrderId).getSingleResult().map(value -> ((Number) value).longValue())));
    }

    private String chargeStatus(UUID chargeId) {
        return inTransaction(() -> Panache.getSession().flatMap(session -> session.createNativeQuery("""
                SELECT status FROM oficina_billing.payment_charge WHERE charge_id=:id
                """).setParameter("id", chargeId).getSingleResult().map(Object::toString)));
    }

    private String chargeEmailStatus(UUID chargeId) {
        return inTransaction(() -> Panache.getSession().flatMap(session -> session.createNativeQuery("""
                SELECT status FROM oficina_billing.billing_charge_email_outbox WHERE charge_id=:id
                """).setParameter("id", chargeId).getSingleResult().map(Object::toString)));
    }

    private JsonNode receiveEvent(String type) throws Exception {
        try (var sqs = SqsClient.builder().endpointOverride(java.net.URI.create(endpoint)).region(Region.US_EAST_1)
                .credentialsProvider(StaticCredentialsProvider.create(AwsBasicCredentials.create("test", "test")))
                .build()) {
            for (int attempt = 0; attempt < 10; attempt++) {
                var response = sqs.receiveMessage(ReceiveMessageRequest.builder().queueUrl(osQueueUrl)
                        .maxNumberOfMessages(10).waitTimeSeconds(1).build());
                for (Message message : response.messages()) {
                    JsonNode event = MAPPER.readTree(message.body());
                    sqs.deleteMessage(request -> request.queueUrl(osQueueUrl).receiptHandle(message.receiptHandle()));
                    if (type.equals(event.path("type").asText())) {
                        return event;
                    }
                }
            }
        }
        throw new AssertionError("Expected event was not published: " + type);
    }

    private void publishExecutionEvent(String payload, UUID eventId, UUID workOrderId) {
        try (var sns = SnsClient.builder().endpointOverride(java.net.URI.create(endpoint))
                .region(Region.US_EAST_1)
                .credentialsProvider(StaticCredentialsProvider.create(AwsBasicCredentials.create("test", "test")))
                .build()) {
            sns.publish(PublishRequest.builder().topicArn(executionTopicArn).message(payload)
                    .messageGroupId(workOrderId.toString()).messageDeduplicationId(eventId.toString())
                    .messageAttributes(java.util.Map.of("type",
                            software.amazon.awssdk.services.sns.model.MessageAttributeValue.builder()
                                    .dataType("String").stringValue("execution.completed").build()))
                    .build());
        }
    }

    private void drainOsQueue() {
        try (var sqs = SqsClient.builder().endpointOverride(java.net.URI.create(endpoint)).region(Region.US_EAST_1)
                .credentialsProvider(StaticCredentialsProvider.create(AwsBasicCredentials.create("test", "test")))
                .build()) {
            for (int attempt = 0; attempt < 5; attempt++) {
                var response = sqs.receiveMessage(ReceiveMessageRequest.builder().queueUrl(osQueueUrl)
                        .maxNumberOfMessages(10).waitTimeSeconds(1).build());
                if (response.messages().isEmpty()) {
                    return;
                }
                response.messages().forEach(message -> sqs.deleteMessage(request -> request.queueUrl(osQueueUrl)
                        .receiptHandle(message.receiptHandle())));
            }
        }
    }

    private <T> T inTransaction(Supplier<Uni<T>> action) {
        return await(() -> Panache.withTransaction(action));
    }

    private <T> T await(Supplier<Uni<T>> action) {
        try {
            return VertxContextSupport.subscribeAndAwait(action::get);
        } catch (Throwable exception) {
            throw new IllegalStateException("Falha ao aguardar fluxo reativo de integração", exception);
        }
    }
}
