package br.com.fiap.postech.soat16.billing.payment.domain.model;

import java.math.BigDecimal;
import java.util.UUID;

/** Order de pagamento como o gateway a informa. Nada aqui é confiável antes de {@link #matches}. */
public record PaymentOrder(String id, PaymentOrderStatus status, String externalReference, BigDecimal totalAmount,
        BigDecimal paidAmount, String currency, String qrData) {

    /**
     * Confere se a order é desta cobrança. O valor pago pode superar o cobrado (juros do parcelamento ficam com
     * o pagador), mas nunca ficar abaixo.
     */
    public boolean matches(UUID chargeId, BigDecimal amount, String chargeCurrency) {
        return chargeId.toString().equals(externalReference)
                && chargeCurrency.equals(currency)
                && totalAmount != null && totalAmount.compareTo(amount) == 0
                && (status != PaymentOrderStatus.PAID || paidAmount != null && paidAmount.compareTo(amount) >= 0);
    }
}
