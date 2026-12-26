package br.com.fiap.postech.soat16.billing.payment.domain.model;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("PaymentOrder — conferência da order contra a cobrança")
class PaymentOrderTest {
    private static final UUID CHARGE_ID = UUID.fromString("00000000-0000-4000-8000-000000000801");
    private static final BigDecimal AMOUNT = new BigDecimal("125.50");

    @Test
    @DisplayName("aceita valor, moeda e referência iguais, sem depender da escala do decimal")
    void acceptsMatchingOrder() {
        assertTrue(order(PaymentOrderStatus.PAID, CHARGE_ID.toString(), "125.5", "125.50", "BRL"));
        assertTrue(order(PaymentOrderStatus.OPEN, CHARGE_ID.toString(), "125.50", "0", "BRL"));
    }

    @Test
    @DisplayName("aceita valor pago maior, porque juros do parcelamento são do pagador")
    void acceptsInstallmentInterest() {
        assertTrue(order(PaymentOrderStatus.PAID, CHARGE_ID.toString(), "125.50", "131.20", "BRL"));
    }

    @Test
    @DisplayName("recusa referência, valor, moeda ou valor pago divergentes ou ausentes")
    void rejectsDivergentOrder() {
        assertFalse(order(PaymentOrderStatus.PAID, UUID.randomUUID().toString(), "125.50", "125.50", "BRL"));
        assertFalse(order(PaymentOrderStatus.PAID, null, "125.50", "125.50", "BRL"));
        assertFalse(order(PaymentOrderStatus.PAID, CHARGE_ID.toString(), "1.00", "125.50", "BRL"));
        assertFalse(order(PaymentOrderStatus.PAID, CHARGE_ID.toString(), null, "125.50", "BRL"));
        assertFalse(order(PaymentOrderStatus.PAID, CHARGE_ID.toString(), "125.50", "125.50", "ARS"));
        assertFalse(order(PaymentOrderStatus.PAID, CHARGE_ID.toString(), "125.50", "125.50", null));
        assertFalse(order(PaymentOrderStatus.PAID, CHARGE_ID.toString(), "125.50", "125.49", "BRL"));
        assertFalse(order(PaymentOrderStatus.PAID, CHARGE_ID.toString(), "125.50", null, "BRL"));
    }

    private static boolean order(PaymentOrderStatus status, String reference, String total, String paid,
            String currency) {
        return new PaymentOrder("ORD", status, reference, decimal(total), decimal(paid), currency, "qr")
                .matches(CHARGE_ID, AMOUNT, "BRL");
    }

    private static BigDecimal decimal(String value) {
        return value == null ? null : new BigDecimal(value);
    }
}
