package br.com.fiap.postech.soat16.billing.payment.adapter.out.payment;

import java.math.BigDecimal;
import java.util.List;
import java.util.Objects;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

import br.com.fiap.postech.soat16.billing.payment.domain.model.PaymentOrder;
import br.com.fiap.postech.soat16.billing.payment.domain.model.PaymentOrderStatus;

@JsonIgnoreProperties(ignoreUnknown = true)
public record MercadoPagoOrderResponse(String id, String status, String currency,
        @JsonProperty("external_reference") String externalReference,
        @JsonProperty("total_amount") BigDecimal totalAmount, Transactions transactions,
        @JsonProperty("type_response") TypeResponse typeResponse) {
    private static final String PROCESSED = "processed";

    PaymentOrder toDomain() {
        return new PaymentOrder(id, domainStatus(), externalReference, totalAmount, paidAmount(), currency,
                typeResponse == null ? null : typeResponse.qrData());
    }

    // Status novo ou não documentado para QR fica em aberto: só um estado conhecido decide a cobrança.
    private PaymentOrderStatus domainStatus() {
        return switch (status == null ? "" : status) {
            case PROCESSED -> PaymentOrderStatus.PAID;
            case "failed" -> PaymentOrderStatus.DECLINED;
            case "expired", "canceled" -> PaymentOrderStatus.EXPIRED;
            default -> PaymentOrderStatus.OPEN;
        };
    }

    private BigDecimal paidAmount() {
        if (transactions == null) {
            return BigDecimal.ZERO;
        }
        return transactions.payments().stream().filter(payment -> PROCESSED.equals(payment.status()))
                .map(Payment::paidAmount).filter(Objects::nonNull).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Transactions(List<Payment> payments) {
        public Transactions {
            payments = payments == null ? List.of() : List.copyOf(payments);
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Payment(String status, @JsonProperty("paid_amount") BigDecimal paidAmount) { }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record TypeResponse(@JsonProperty("qr_data") String qrData) { }
}
