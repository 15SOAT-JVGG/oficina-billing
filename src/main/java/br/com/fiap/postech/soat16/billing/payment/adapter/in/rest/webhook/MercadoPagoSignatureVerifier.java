package br.com.fiap.postech.soat16.billing.payment.adapter.in.rest.webhook;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import jakarta.enterprise.context.ApplicationScoped;

import org.eclipse.microprofile.config.inject.ConfigProperty;

/**
 * Confere o {@code x-signature} do Mercado Pago: HMAC-SHA256 do manifesto
 * {@code id:<data.id>;request-id:<x-request-id>;ts:<ts>;}, o mesmo do SDK oficial. O {@code ts} não limita a idade
 * da notificação: repetir uma antiga só provoca nova consulta à API, que não muda cobrança já decidida.
 */
@ApplicationScoped
public class MercadoPagoSignatureVerifier {
    private static final String ALGORITHM = "HmacSHA256";
    private static final Pattern HEADER = Pattern.compile("\\s*ts=(\\d{1,20})\\s*,\\s*v1=([0-9a-fA-F]{64})\\s*");

    @ConfigProperty(name = "app.payment.mercado-pago.webhook-secret")
    Optional<String> secret;

    public boolean isValid(String signature, String requestId, String orderId) {
        if (secret.isEmpty() || secret.get().isBlank() || signature == null || orderId == null || orderId.isBlank()) {
            return false;
        }
        Matcher header = HEADER.matcher(signature);
        if (!header.matches()) {
            return false;
        }
        byte[] received = HexFormat.of().parseHex(header.group(2));
        // O SDK assina o id como recebido; a doc geral de webhooks pede minúsculas quando ele é alfanumérico.
        return MessageDigest.isEqual(hmac(orderId, requestId, header.group(1)), received)
                || MessageDigest.isEqual(hmac(orderId.toLowerCase(Locale.ROOT), requestId, header.group(1)), received);
    }

    private byte[] hmac(String orderId, String requestId, String timestamp) {
        String request = requestId == null || requestId.isBlank() ? "" : "request-id:" + requestId + ";";
        String manifest = "id:" + orderId + ";" + request + "ts:" + timestamp + ";";
        try {
            Mac mac = Mac.getInstance(ALGORITHM);
            mac.init(new SecretKeySpec(secret.orElseThrow().getBytes(StandardCharsets.UTF_8), ALGORITHM));
            return mac.doFinal(manifest.getBytes(StandardCharsets.UTF_8));
        } catch (GeneralSecurityException exception) {
            throw new IllegalStateException("HMAC-SHA256 is unavailable", exception);
        }
    }
}
