package br.com.fiap.postech.soat16.billing.payment.adapter.in.rest.controller;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.client.WireMock.urlMatching;
import static io.restassured.RestAssured.given;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.time.OffsetDateTime;
import java.util.HexFormat;
import java.util.UUID;
import java.util.function.Supplier;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import javax.imageio.ImageIO;

import jakarta.inject.Inject;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.google.zxing.BinaryBitmap;
import com.google.zxing.RGBLuminanceSource;
import com.google.zxing.common.HybridBinarizer;
import com.google.zxing.qrcode.QRCodeReader;

import br.com.fiap.postech.soat16.billing.payment.adapter.out.messaging.ChargeEmailWorker;
import br.com.fiap.postech.soat16.billing.payment.adapter.out.payment.MercadoPagoOrderFixture;
import br.com.fiap.postech.soat16.billing.payment.adapter.out.payment.MercadoPagoTestProfile;
import br.com.fiap.postech.soat16.billing.payment.adapter.out.payment.PaymentGatewayWorker;
import br.com.fiap.postech.soat16.billing.payment.application.PaymentService;
import br.com.fiap.postech.soat16.billing.payment.application.command.ExecutionCompletedCommand;
import br.com.fiap.postech.soat16.billing.shared.test.infrastructure.MercadoPagoWireMockResource;
import br.com.fiap.postech.soat16.billing.shared.test.infrastructure.PostgresTestResource;

import io.quarkus.hibernate.reactive.panache.Panache;
import io.quarkus.mailer.Mail;
import io.quarkus.mailer.MockMailbox;
import io.quarkus.test.common.QuarkusTestResource;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.TestProfile;
import io.quarkus.vertx.VertxContextSupport;
import io.restassured.response.ValidatableResponse;
import io.smallrye.mutiny.Uni;

@QuarkusTest
@TestProfile(MercadoPagoTestProfile.class)
@QuarkusTestResource(PostgresTestResource.class)
@QuarkusTestResource(MercadoPagoWireMockResource.class)
@DisplayName("Pagamento pelo Mercado Pago — cobrança, webhook e reconciliação")
class MercadoPagoWebhookControllerIT {
    private static final String WEBHOOK = "/v1/public/payments/mercado-pago/webhook";
    private static final String ORDERS = "/v1/orders";
    private static final String REQUEST_ID = "bb56a2f1-6aae-46ac-982e-9dcd3581d08e";
    private static final String TIMESTAMP = "1742505638683";

    @Inject PaymentService payments;
    @Inject PaymentGatewayWorker worker;
    @Inject ChargeEmailWorker emails;
    @Inject MockMailbox mailbox;

    WireMockServer mercadoPago;

    private final String orderId = newOrderId();
    private UUID chargeId;
    private UUID workOrderId;
    private String customerEmail;

    @BeforeEach
    void prepare() {
        mercadoPago.resetAll();
        mailbox.clear();
        issueCharge("'infinity'");
    }

    private void issueCharge(String otherChargesLease) {
        workOrderId = UUID.randomUUID();
        customerEmail = workOrderId + "@example.invalid";
        UUID estimateId = UUID.randomUUID();
        UUID customerId = UUID.randomUUID();
        UUID sagaId = UUID.randomUUID();
        UUID correlationId = UUID.randomUUID();
        execute("""
                INSERT INTO oficina_billing.estimate
                    (estimate_id, work_order_id, customer_id, customer_email, opening_event_id, saga_id,
                     correlation_id, total_amount, created_at, status, decision)
                VALUES ('%s', '%s', '%s', '%s', '%s', '%s', '%s', 125.50, now(), 'APPROVED', 'APPROVED')
                """.formatted(estimateId, workOrderId, customerId, customerEmail, UUID.randomUUID(), sagaId,
                correlationId));
        // Cobranças de outros testes ficam fora do lote sem serem apagadas.
        execute("UPDATE oficina_billing.payment_charge SET gateway_lease_until = " + otherChargesLease);
        execute("UPDATE oficina_billing.billing_charge_email_outbox SET status = 'SENT'");
        await(() -> payments.processExecutionCompleted(new ExecutionCompletedCommand(UUID.randomUUID(), workOrderId,
                estimateId, sagaId, correlationId, UUID.randomUUID(), OffsetDateTime.now(), null, null)));
        chargeId = await(() -> payments.findCustomerCharge(workOrderId, customerId)).id();
    }

    @Nested
    @DisplayName("Emissão")
    class Issue {
        @Test
        @DisplayName("envia por e-mail o QR gerado do qr_data, uma única vez")
        void emailsQrCode() throws Exception {
            issueOrder();
            await(emails::processNext);
            await(emails::processNext);

            assertEquals(1, mailbox.getMailsSentTo(customerEmail).size());
            Mail mail = mailbox.getMailsSentTo(customerEmail).getFirst();
            assertTrue(mail.getText().contains(MercadoPagoOrderFixture.QR_DATA));
            assertTrue(mail.getHtml().contains("cid:qr-cobranca@oficina"));
            assertEquals(MercadoPagoOrderFixture.QR_DATA, readQr(mail));
        }

        @Test
        @DisplayName("sem order criada não há e-mail nem evento de pagamento")
        void staysPendingWhenGatewayFails() {
            mercadoPago.stubFor(post(ORDERS).willReturn(aResponse().withStatus(500)));

            await(worker::processNextBatch);
            await(emails::processNext);

            assertEquals("PENDING", chargeStatus());
            assertTrue(mailbox.getMailsSentTo(customerEmail).isEmpty());
        }

        @Test
        @DisplayName("nova tentativa após timeout reusa a chave e a cobrança fica com uma só order")
        void retryAfterTimeoutReusesIdempotencyKey() {
            mercadoPago.stubFor(post(ORDERS).willReturn(okJson(created())
                    .withFixedDelay(MercadoPagoWireMockResource.READ_TIMEOUT_MILLIS * 2)));
            await(worker::processNextBatch);
            assertEquals("PENDING", chargeStatus());
            assertNull(gatewayOrderId());

            issueOrder();
            stubOrder(created());
            nextAttempt();

            mercadoPago.verify(2, postRequestedFor(urlEqualTo(ORDERS))
                    .withHeader("X-Idempotency-Key", equalTo(workOrderId.toString())));
            mercadoPago.verify(2, postRequestedFor(urlEqualTo(ORDERS)));
            assertEquals(orderId, gatewayOrderId());
        }

        @Test
        @DisplayName("order criada para outra cobrança não é registrada")
        void ignoresForeignOrder() {
            mercadoPago.stubFor(post(ORDERS).willReturn(okJson(
                    MercadoPagoOrderFixture.created(orderId, UUID.randomUUID(), "125.50"))));

            await(worker::processNextBatch);

            assertNull(gatewayOrderId());
        }
    }

    @Nested
    @DisplayName("Webhook")
    class Webhook {
        @Test
        @DisplayName("assinado confirma o pagamento depois de consultar a order")
        void confirmsPayment() {
            issueOrder();
            stubOrder(processed("125.50", "125.50"));

            notifyOrder(orderId).statusCode(200);

            assertEquals("PAID", chargeStatus());
            assertEquals(1, events("payment.confirmed"));
            mercadoPago.verify(1, getRequestedFor(urlEqualTo(ORDERS + "/" + orderId)));
        }

        @Test
        @DisplayName("assinatura inválida, ausente ou de outra order é recusada sem consultar nem mudar nada")
        void rejectsInvalidSignature() {
            issueOrder();
            stubOrder(processed("125.50", "125.50"));

            send(orderId, "ts=" + TIMESTAMP + ",v1=" + "0".repeat(64)).statusCode(401);
            send(orderId, "garbage").statusCode(401);
            send(orderId, signature(newOrderId())).statusCode(401);
            given().queryParam("data.id", orderId).queryParam("type", "order").post(WEBHOOK).then().statusCode(401);

            assertEquals("PENDING", chargeStatus());
            assertEquals(0, events("payment.confirmed"));
            mercadoPago.verify(0, getRequestedFor(urlMatching(ORDERS + "/.*")));
        }

        @Test
        @DisplayName("repetido ou fora de ordem não muda a cobrança paga")
        void ignoresRepeatedAndOutOfOrder() {
            issueOrder();
            stubOrder(created());
            notifyOrder(orderId).statusCode(200);
            assertEquals("PENDING", chargeStatus());

            stubOrder(processed("125.50", "125.50"));
            notifyOrder(orderId).statusCode(200);
            notifyOrder(orderId).statusCode(200);
            stubOrder(MercadoPagoOrderFixture.finished(orderId, chargeId, "125.50", "expired"));
            notifyOrder(orderId).statusCode(200);

            assertEquals("PAID", chargeStatus());
            assertEquals(1, events("payment.confirmed"));
            assertEquals(0, events("payment.declined"));
        }

        @Test
        @DisplayName("order com valor pago ou referência divergente não confirma")
        void refusesDivergentOrder() {
            issueOrder();
            stubOrder(processed("125.50", "1.00"));
            notifyOrder(orderId).statusCode(200);
            stubOrder(processed("1.00", "1.00"));
            notifyOrder(orderId).statusCode(200);
            stubOrder(MercadoPagoOrderFixture.processed(orderId, UUID.randomUUID(), "125.50", "125.50"));
            notifyOrder(orderId).statusCode(200);
            stubOrder(processed("125.50", "125.50").replace("BRL", "ARS"));
            notifyOrder(orderId).statusCode(200);

            assertEquals("PENDING", chargeStatus());
            assertEquals(0, events("payment.confirmed"));
        }

        @Test
        @DisplayName("falha na consulta responde erro para o Mercado Pago reenviar")
        void asksForRedeliveryWhenLookupFails() {
            issueOrder();
            mercadoPago.stubFor(get(ORDERS + "/" + orderId).willReturn(aResponse().withStatus(500)));

            notifyOrder(orderId).statusCode(500);

            assertEquals("PENDING", chargeStatus());
        }

        @Test
        @DisplayName("order desconhecida é reconhecida sem consultar a API")
        void acknowledgesUnknownOrder() {
            notifyOrder(newOrderId()).statusCode(200);

            mercadoPago.verify(0, getRequestedFor(urlMatching(ORDERS + "/.*")));
        }

        @Test
        @DisplayName("retorno do navegador não é rota de pagamento")
        void browserReturnIsNotPayment() {
            issueOrder();
            stubOrder(processed("125.50", "125.50"));

            given().queryParam("data.id", orderId).queryParam("status", "approved").get(WEBHOOK)
                    .then().statusCode(405);

            assertEquals("PENDING", chargeStatus());
        }
    }

    @Nested
    @DisplayName("Reconciliação periódica")
    class Reconciliation {
        @Test
        @DisplayName("confirma o pagamento mesmo sem webhook")
        void confirmsWithoutWebhook() {
            issueOrder();
            stubOrder(processed("125.50", "125.50"));

            nextAttempt();

            assertEquals("PAID", chargeStatus());
            assertEquals(1, events("payment.confirmed"));
        }

        @Test
        @DisplayName("order expirada sem pagamento dá lugar a outra, com chave nova e novo e-mail")
        void reissuesExpiredOrder() {
            issueOrder();
            await(emails::processNext);
            stubOrder(MercadoPagoOrderFixture.finished(orderId, chargeId, "125.50", "expired"));
            nextAttempt();
            assertNull(gatewayOrderId());

            String replacement = newOrderId();
            mercadoPago.resetAll();
            mercadoPago.stubFor(post(ORDERS).willReturn(okJson(
                    MercadoPagoOrderFixture.created(replacement, chargeId, "125.50"))));
            nextAttempt();
            await(emails::processNext);

            assertEquals(replacement, gatewayOrderId());
            assertEquals("PENDING", chargeStatus());
            assertEquals(2, mailbox.getMailsSentTo(customerEmail).size());
            assertNotEquals(workOrderId.toString(), mercadoPago.findAll(postRequestedFor(urlEqualTo(ORDERS)))
                    .getFirst().getHeader("X-Idempotency-Key"));
        }
    }

    @Test
    @DisplayName("cobrança nova passa na frente das que já foram consultadas")
    void newChargeIsLeasedBeforePolledOnes() {
        UUID polled = chargeId;
        execute("UPDATE oficina_billing.payment_charge SET gateway_lease_until = now() - interval '1 minute' "
                + "WHERE charge_id = '" + polled + "'");
        issueCharge("now() - interval '1 minute'");

        assertEquals(chargeId, await(() -> payments.leasePending(1)).getFirst().id());
    }

    private void issueOrder() {
        mercadoPago.stubFor(post(ORDERS).willReturn(okJson(created())));
        nextAttempt();
    }

    private void nextAttempt() {
        execute("UPDATE oficina_billing.payment_charge SET gateway_lease_until = NULL WHERE charge_id = '" + chargeId + "'");
        await(worker::processNextBatch);
    }

    private String created() {
        return MercadoPagoOrderFixture.created(orderId, chargeId, "125.50");
    }

    private String processed(String total, String paid) {
        return MercadoPagoOrderFixture.processed(orderId, chargeId, total, paid);
    }

    private void stubOrder(String body) {
        mercadoPago.stubFor(get(ORDERS + "/" + orderId).willReturn(okJson(body)));
    }

    private ValidatableResponse notifyOrder(String id) {
        return send(id, signature(id));
    }

    // O corpo mente de propósito: não é assinado, então nada nele pode influenciar o resultado.
    private ValidatableResponse send(String id, String signature) {
        return given().queryParam("data.id", id).queryParam("type", "order")
                .header("x-signature", signature).header("x-request-id", REQUEST_ID)
                .contentType("application/json")
                .body("{\"action\":\"order.processed\",\"type\":\"order\",\"data\":{\"id\":\"%s\",\"status\":\"processed\"}}"
                        .formatted(id))
                .post(WEBHOOK).then();
    }

    private static String signature(String id) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(MercadoPagoWireMockResource.WEBHOOK_SECRET.getBytes(StandardCharsets.UTF_8),
                    "HmacSHA256"));
            String manifest = "id:%s;request-id:%s;ts:%s;".formatted(id, REQUEST_ID, TIMESTAMP);
            return "ts=" + TIMESTAMP + ",v1="
                    + HexFormat.of().formatHex(mac.doFinal(manifest.getBytes(StandardCharsets.UTF_8)));
        } catch (java.security.GeneralSecurityException exception) {
            throw new IllegalStateException("HMAC indisponível na JVM de teste", exception);
        }
    }

    private static String readQr(Mail mail) throws Exception {
        byte[] png = mail.getAttachments().getFirst().getData() == null ? null
                : bytes(mail.getAttachments().getFirst());
        BufferedImage image = ImageIO.read(new ByteArrayInputStream(png));
        int[] pixels = image.getRGB(0, 0, image.getWidth(), image.getHeight(), null, 0, image.getWidth());
        return new QRCodeReader().decode(new BinaryBitmap(new HybridBinarizer(
                new RGBLuminanceSource(image.getWidth(), image.getHeight(), pixels)))).getText();
    }

    private static byte[] bytes(io.quarkus.mailer.Attachment attachment) {
        var output = new java.io.ByteArrayOutputStream();
        io.smallrye.mutiny.Multi.createFrom().publisher(attachment.getData()).subscribe().asIterable()
                .forEach(output::write);
        return output.toByteArray();
    }

    private static String newOrderId() {
        return "ORD" + UUID.randomUUID().toString().replace("-", "").substring(0, 26).toUpperCase(java.util.Locale.ROOT);
    }

    private String chargeStatus() {
        return (String) scalar("SELECT status FROM oficina_billing.payment_charge WHERE charge_id='" + chargeId + "'");
    }

    private String gatewayOrderId() {
        return (String) scalar("SELECT gateway_order_id FROM oficina_billing.payment_charge WHERE charge_id='"
                + chargeId + "'");
    }

    private long events(String type) {
        return ((Number) scalar("SELECT count(*) FROM oficina_billing.billing_event_outbox WHERE work_order_id='"
                + workOrderId + "' AND event_type='" + type + "'")).longValue();
    }

    private static Object scalar(String sql) {
        return await(() -> Panache.withSession(() -> Panache.getSession()
                .flatMap(session -> session.createNativeQuery(sql).getSingleResultOrNull())));
    }

    private static void execute(String sql) {
        await(() -> Panache.withTransaction(() -> Panache.getSession()
                .flatMap(session -> session.createNativeQuery(sql).executeUpdate())));
    }

    private static <T> T await(Supplier<Uni<T>> action) {
        try {
            return VertxContextSupport.subscribeAndAwait(action);
        } catch (Throwable exception) {
            throw new IllegalStateException("Falha ao aguardar operação reativa", exception);
        }
    }
}
