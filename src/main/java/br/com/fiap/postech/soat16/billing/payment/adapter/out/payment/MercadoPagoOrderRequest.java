package br.com.fiap.postech.soat16.billing.payment.adapter.out.payment;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.UUID;

import com.fasterxml.jackson.annotation.JsonProperty;

/** Corpo de {@code POST /v1/orders} para QR dinâmico. Valores são strings com duas casas, sem dado do cliente. */
public record MercadoPagoOrderRequest(String type, @JsonProperty("total_amount") String totalAmount,
        @JsonProperty("external_reference") String externalReference, String description,
        @JsonProperty("expiration_time") String expirationTime, Config config, Transactions transactions,
        List<Item> items) {

    public MercadoPagoOrderRequest {
        items = List.copyOf(items);
    }

    static MercadoPagoOrderRequest dynamicQr(UUID chargeId, BigDecimal amount, String externalPosId,
            String expirationTime) {
        String value = amount.setScale(2, RoundingMode.UNNECESSARY).toPlainString();
        return new MercadoPagoOrderRequest("qr", value, chargeId.toString(), "Ordem de serviço da oficina",
                expirationTime, new Config(new Qr(externalPosId, "dynamic")),
                new Transactions(List.of(new Payment(value))),
                List.of(new Item("Ordem de serviço", value, 1, "unit")));
    }

    public record Config(Qr qr) { }

    public record Qr(@JsonProperty("external_pos_id") String externalPosId, String mode) { }

    public record Transactions(List<Payment> payments) {
        public Transactions {
            payments = List.copyOf(payments);
        }
    }

    public record Payment(String amount) { }

    public record Item(String title, @JsonProperty("unit_price") String unitPrice, int quantity,
            @JsonProperty("unit_measure") String unitMeasure) { }
}
