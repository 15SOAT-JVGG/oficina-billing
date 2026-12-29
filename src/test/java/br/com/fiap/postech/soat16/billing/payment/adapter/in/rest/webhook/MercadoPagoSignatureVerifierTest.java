package br.com.fiap.postech.soat16.billing.payment.adapter.in.rest.webhook;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Optional;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

/** Assinaturas esperadas calculadas fora do Java, com {@code openssl dgst -sha256 -hmac}. */
@DisplayName("MercadoPagoSignatureVerifier — x-signature")
class MercadoPagoSignatureVerifierTest {
    private static final String ORDER_ID = "ORD01JQ4S4KY8HWQ6NA5PXB65B3D3";
    private static final String REQUEST_ID = "bb56a2f1-6aae-46ac-982e-9dcd3581d08e";
    private static final String TIMESTAMP = "ts=1742505638683,v1=";
    private static final String VALID = TIMESTAMP + "a906cb996edbcdfce56e84d0e500e7a0e2a7fd2449df65f7e30d98719c67070b";
    private static final String LOWERCASE_ID = TIMESTAMP
            + "dd4d857700ae2cca5a4a3e52b51ad807c9a9d68c57c3e2509a927afab9581934";
    private static final String WITHOUT_REQUEST_ID = TIMESTAMP
            + "9fe936a15d21e72ae7983460a5d8a301c94de53e098cc5a4e66717ad5f36e7e4";

    @Test
    @DisplayName("aceita o manifesto do SDK, o de id minúsculo e o sem x-request-id")
    void acceptsDocumentedManifests() {
        var verifier = verifier("fake-webhook-secret");
        assertTrue(verifier.isValid(VALID, REQUEST_ID, ORDER_ID));
        assertTrue(verifier.isValid(LOWERCASE_ID, REQUEST_ID, ORDER_ID));
        assertTrue(verifier.isValid(WITHOUT_REQUEST_ID, null, ORDER_ID));
    }

    @Test
    @DisplayName("recusa id, request-id, instante ou segredo diferentes dos assinados")
    void rejectsTamperedInput() {
        var verifier = verifier("fake-webhook-secret");
        assertFalse(verifier.isValid(VALID, REQUEST_ID, "ORD01JQ4S4KY8HWQ6NA5PXB65B3D4"));
        assertFalse(verifier.isValid(VALID, "other", ORDER_ID));
        assertFalse(verifier.isValid(VALID, null, ORDER_ID));
        assertFalse(verifier.isValid(VALID.replace("ts=1", "ts=2"), REQUEST_ID, ORDER_ID));
        assertFalse(verifier("other-secret").isValid(VALID, REQUEST_ID, ORDER_ID));
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", "garbage", "ts=1,v1=", "v1=abc", "ts=abc,v1=00", "ts=1,v1=zz"})
    @DisplayName("recusa cabeçalho ausente ou malformado")
    void rejectsMalformedHeader(String header) {
        assertFalse(verifier("fake-webhook-secret").isValid(header, REQUEST_ID, ORDER_ID));
    }

    @Test
    @DisplayName("sem segredo configurado ou sem data.id recusa tudo")
    void failsClosed() {
        var unconfigured = new MercadoPagoSignatureVerifier();
        unconfigured.secret = Optional.empty();
        assertFalse(unconfigured.isValid(VALID, REQUEST_ID, ORDER_ID));
        assertFalse(verifier(" ").isValid(VALID, REQUEST_ID, ORDER_ID));
        assertFalse(verifier("fake-webhook-secret").isValid(VALID, REQUEST_ID, null));
    }

    private static MercadoPagoSignatureVerifier verifier(String secret) {
        var verifier = new MercadoPagoSignatureVerifier();
        verifier.secret = Optional.of(secret);
        return verifier;
    }
}
