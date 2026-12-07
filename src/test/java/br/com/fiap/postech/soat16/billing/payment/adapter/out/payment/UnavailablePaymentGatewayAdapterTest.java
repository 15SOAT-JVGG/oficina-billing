package br.com.fiap.postech.soat16.billing.payment.adapter.out.payment;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.math.BigDecimal;
import java.util.UUID;
import java.util.concurrent.CompletionException;
import java.util.concurrent.TimeoutException;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("UnavailablePaymentGatewayAdapter — produção fail closed")
class UnavailablePaymentGatewayAdapterTest {
    @Test
    @DisplayName("mantém pagamento pendente sem gateway real configurado")
    void doesNotConfirmPayment() {
        var adapter = new UnavailablePaymentGatewayAdapter();
        UUID workOrderId = UUID.randomUUID();
        var exception = assertThrows(CompletionException.class, () -> adapter.charge(UUID.randomUUID(),
                workOrderId, new BigDecimal("25.00"), "BRL", workOrderId.toString()).await().indefinitely());
        assertEquals(TimeoutException.class, exception.getCause().getClass());
    }
}
