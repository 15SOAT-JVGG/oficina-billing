package br.com.fiap.postech.soat16.billing.payment.adapter.out.payment;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.lang.reflect.Field;
import java.math.BigDecimal;
import java.time.Duration;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import br.com.fiap.postech.soat16.billing.payment.domain.model.PaymentOutcome;

@DisplayName("FakePaymentGatewayAdapter — gateway controlável")
class FakePaymentGatewayAdapterTest {
    @Test
    @DisplayName("aprova pagamento por configuração")
    void approves() throws Exception {
        var adapter = adapter("APPROVED", Duration.ZERO);
        UUID workOrderId = UUID.randomUUID();
        assertEquals(PaymentOutcome.APPROVED, adapter.charge(UUID.randomUUID(), workOrderId,
                new BigDecimal("15.00"), "BRL", workOrderId.toString()).await().indefinitely());
    }

    @Test
    @DisplayName("recusa pagamento por configuração")
    void declines() throws Exception {
        var adapter = adapter("DECLINED", Duration.ZERO);
        UUID workOrderId = UUID.randomUUID();
        assertEquals(PaymentOutcome.DECLINED, adapter.charge(UUID.randomUUID(), workOrderId,
                new BigDecimal("15.00"), "BRL", workOrderId.toString()).await().indefinitely());
    }

    @Test
    @DisplayName("permite controlar atraso e não converte timeout em recusa")
    void delaysAndTimesOut() throws Exception {
        var delayed = adapter("APPROVED", Duration.ofMillis(5));
        UUID workOrderId = UUID.randomUUID();
        assertEquals(PaymentOutcome.APPROVED, delayed.charge(UUID.randomUUID(), workOrderId,
                new BigDecimal("15.00"), "BRL", workOrderId.toString()).await().indefinitely());
        var timeout = adapter("TIMEOUT", Duration.ZERO);
        UUID timeoutWorkOrderId = UUID.randomUUID();
        var exception = assertThrows(java.util.concurrent.CompletionException.class, () -> timeout.charge(UUID.randomUUID(),
                timeoutWorkOrderId, new BigDecimal("15.00"), "BRL", timeoutWorkOrderId.toString())
                .await().indefinitely());
        assertEquals(java.util.concurrent.TimeoutException.class, exception.getCause().getClass());
    }

    @Test
    @DisplayName("recusa chave de idempotência ou moeda incompatível")
    void validatesRequest() throws Exception {
        var adapter = adapter("APPROVED", Duration.ZERO);
        assertThrows(IllegalArgumentException.class, () -> adapter.charge(UUID.randomUUID(), UUID.randomUUID(),
                new BigDecimal("15.00"), "BRL", "another-key").await().indefinitely());
        assertThrows(IllegalArgumentException.class, () -> adapter.charge(UUID.randomUUID(), UUID.randomUUID(),
                new BigDecimal("15.00"), "USD", "work-order").await().indefinitely());
    }

    @Test
    @DisplayName("outcome inválido falha fechado sem aprovar pagamento")
    void failsClosedForUnknownOutcome() throws Exception {
        var adapter = adapter("APPROVE", Duration.ZERO);
        UUID workOrderId = UUID.randomUUID();
        var exception = assertThrows(IllegalStateException.class,
                () -> adapter.charge(UUID.randomUUID(), workOrderId, new BigDecimal("15.00"), "BRL",
                        workOrderId.toString()).await().indefinitely());
        assertEquals("Unknown fake payment outcome", exception.getMessage());
    }

    private FakePaymentGatewayAdapter adapter(String outcome, Duration delay) throws Exception {
        var adapter = new FakePaymentGatewayAdapter();
        set(adapter, "outcome", outcome);
        set(adapter, "delay", delay);
        return adapter;
    }

    private void set(Object instance, String fieldName, Object value) throws Exception {
        Field field = instance.getClass().getDeclaredField(fieldName);
        field.setAccessible(true);
        field.set(instance, value);
    }
}
