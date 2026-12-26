package br.com.fiap.postech.soat16.billing.payment.adapter.out.payment;

/** Corpos no formato das respostas documentadas de {@code /v1/orders} para QR. */
public final class MercadoPagoOrderFixture {
    public static final String QR_DATA = "00020101021243650016COM.MERCADOLIBRE02013063638f1192a-5fd1-4180-a180-8bcae3556bc3";

    private MercadoPagoOrderFixture() {
    }

    public static String created(String orderId, Object chargeId, String amount) {
        return order(orderId, chargeId, amount, "created", "created", "\"status\":\"created\"");
    }

    public static String processed(String orderId, Object chargeId, String amount, String paidAmount) {
        return order(orderId, chargeId, amount, "processed", "accredited",
                "\"paid_amount\":\"%s\",\"status\":\"processed\"".formatted(paidAmount));
    }

    public static String finished(String orderId, Object chargeId, String amount, String status) {
        return order(orderId, chargeId, amount, status, status, "\"status\":\"%s\"".formatted(status));
    }

    private static String order(String orderId, Object chargeId, String amount, String status, String detail,
            String payment) {
        return """
                {"id":"%s","user_id":"5238400195","type":"qr","external_reference":"%s","expiration_time":"PT168H",
                 "processing_mode":"automatic","total_amount":"%s","country_code":"BRA","currency":"BRL",
                 "status":"%s","status_detail":"%s",
                 "config":{"qr":{"external_pos_id":"OFICINACAIXA01","mode":"dynamic"}},
                 "transactions":{"payments":[{"id":"PAY01J67CQQH5904WDBVZEM4JMEP3","amount":"%s",%s}]},
                 "type_response":{"qr_data":"%s"}}
                """.formatted(orderId, chargeId, amount, status, detail, amount, payment, QR_DATA);
    }
}
