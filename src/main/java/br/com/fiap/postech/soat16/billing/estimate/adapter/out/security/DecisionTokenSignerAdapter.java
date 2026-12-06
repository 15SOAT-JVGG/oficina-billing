package br.com.fiap.postech.soat16.billing.estimate.adapter.out.security;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.Base64;
import java.util.UUID;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import jakarta.enterprise.context.ApplicationScoped;

import org.eclipse.microprofile.config.inject.ConfigProperty;

import br.com.fiap.postech.soat16.billing.estimate.application.port.out.DecisionTokenPort;

/** HMAC signer dedicated to single-use estimate links; this is not the identity JWT key. */
@ApplicationScoped
public class DecisionTokenSignerAdapter implements DecisionTokenPort {
    private static final String PREFIX = "v1";
    @ConfigProperty(name = "app.estimate.decision-token-secret")
    String secret;

    @Override public String issue(UUID tokenId, String action) {
        return PREFIX + "." + tokenId + "." + action + "." + sign(tokenId, action);
    }

    @Override public boolean verify(String token) {
        try {
            String[] parts = token.split("\\.", -1);
            if (parts.length != 4 || !PREFIX.equals(parts[0])) {
                return false;
            }
            UUID id = UUID.fromString(parts[1]);
            if (!"APPROVE".equals(parts[2]) && !"REJECT".equals(parts[2])) {
                return false;
            }
            return MessageDigest.isEqual(sign(id, parts[2]).getBytes(StandardCharsets.US_ASCII),
                    parts[3].getBytes(StandardCharsets.US_ASCII));
        } catch (IllegalArgumentException exception) {
            return false;
        }
    }

    @Override public UUID tokenId(String token) { return UUID.fromString(token.split("\\.", -1)[1]); }
    @Override public String action(String token) { return token.split("\\.", -1)[2]; }

    private String sign(UUID id, String action) {
        try {
            byte[] key = Base64.getDecoder().decode(secret);
            if (key.length < 32) {
                throw new IllegalStateException("Decision token secret must be at least 256 bits");
            }
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(key, "HmacSHA256"));
            return Base64.getUrlEncoder().withoutPadding().encodeToString(
                    mac.doFinal((PREFIX + "." + id + "." + action).getBytes(StandardCharsets.UTF_8)));
        } catch (IllegalStateException exception) { throw exception; }
        catch (GeneralSecurityException exception) {
            throw new IllegalStateException("Unable to sign decision token", exception);
        }
    }
}
