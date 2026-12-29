package br.com.fiap.postech.soat16.billing.payment.adapter.out.payment;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.CompletionException;
import java.util.concurrent.TimeoutException;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import br.com.fiap.postech.soat16.billing.payment.domain.model.PaymentOrder;
import br.com.fiap.postech.soat16.billing.payment.domain.model.PaymentOrderStatus;

@DisplayName("FakePaymentGatewayAdapter — gateway controlável")
class FakePaymentGatewayAdapterTest {
    private static final BigDecimal AMOUNT = new BigDecimal("15.00");
    private final UUID chargeId = UUID.randomUUID();
    private final UUID workOrderId = UUID.randomUUID();

    @ParameterizedTest
    @CsvSource({"APPROVED,PAID", "DECLINED,DECLINED", "PENDING,OPEN"})
    @DisplayName("responde pela configuração com uma order que confere com a cobrança")
    void answersByConfiguration(String outcome, PaymentOrderStatus expected) {
        PaymentOrder order = create(adapter(outcome, Duration.ofMillis(5)), workOrderId.toString());

        assertEquals(expected, order.status());
        assertTrue(order.matches(chargeId, AMOUNT, "BRL"));
    }

    @Test
    @DisplayName("consulta a order criada antes de um reinício")
    void findsOrderAfterRestart() {
        PaymentOrder created = create(adapter("PENDING", Duration.ZERO), workOrderId.toString());

        PaymentOrder found = adapter("APPROVED", Duration.ZERO).findOrder(created.id()).await().indefinitely();

        assertEquals(PaymentOrderStatus.PAID, found.status());
        assertTrue(found.matches(chargeId, AMOUNT, "BRL"));
    }

    @Test
    @DisplayName("não converte timeout em recusa")
    void timesOut() {
        var adapter = adapter("TIMEOUT", Duration.ZERO);
        var exception = assertThrows(CompletionException.class, () -> create(adapter, workOrderId.toString()));
        assertEquals(TimeoutException.class, exception.getCause().getClass());
    }

    @Test
    @DisplayName("recusa chave de idempotência ou moeda incompatível")
    void validatesRequest() {
        var adapter = adapter("APPROVED", Duration.ZERO);
        assertThrows(IllegalArgumentException.class, () -> create(adapter, "another-key"));
        assertThrows(IllegalArgumentException.class, () -> adapter.createOrder(chargeId, workOrderId, AMOUNT, "USD",
                workOrderId.toString()).await().indefinitely());
    }

    @Test
    @DisplayName("outcome inválido falha fechado sem aprovar pagamento")
    void failsClosedForUnknownOutcome() {
        var adapter = adapter("APPROVE", Duration.ZERO);
        var exception = assertThrows(IllegalStateException.class, () -> create(adapter, workOrderId.toString()));
        assertEquals("Unknown fake payment outcome", exception.getMessage());
    }

    private PaymentOrder create(FakePaymentGatewayAdapter adapter, String idempotencyKey) {
        return adapter.createOrder(chargeId, workOrderId, AMOUNT, "BRL", idempotencyKey).await().indefinitely();
    }

    private static FakePaymentGatewayAdapter adapter(String outcome, Duration delay) {
        var adapter = new FakePaymentGatewayAdapter();
        adapter.outcome = outcome;
        adapter.delay = delay;
        return adapter;
    }
}
