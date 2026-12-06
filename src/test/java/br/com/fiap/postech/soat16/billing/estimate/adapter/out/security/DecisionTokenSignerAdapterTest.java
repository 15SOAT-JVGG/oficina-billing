package br.com.fiap.postech.soat16.billing.estimate.adapter.out.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Field;
import java.util.Base64;
import java.util.UUID;

import org.junit.jupiter.api.Test;

class DecisionTokenSignerAdapterTest {
    @Test
    void signsAndVerifiesSingleUseActionWithoutExposingSecret() throws Exception {
        DecisionTokenSignerAdapter signer = signer(new byte[32]);
        UUID id = UUID.randomUUID();
        String token = signer.issue(id, "APPROVE");
        assertTrue(signer.verify(token));
        assertEquals(id, signer.tokenId(token));
        assertEquals("APPROVE", signer.action(token));
        assertFalse(signer.verify(token.substring(0, token.length() - 1) + "x"));
        assertFalse(signer.verify("forged"));
        assertFalse(signer.verify("v1." + UUID.randomUUID() + ".DELETE.signature"));
    }

    @Test
    void rejectsSecretsShorterThan256Bits() throws Exception {
        DecisionTokenSignerAdapter signer = signer(new byte[31]);
        assertThrows(IllegalStateException.class, () -> signer.issue(UUID.randomUUID(), "REJECT"));
    }

    private static DecisionTokenSignerAdapter signer(byte[] key) throws Exception {
        DecisionTokenSignerAdapter signer = new DecisionTokenSignerAdapter();
        Field secret = DecisionTokenSignerAdapter.class.getDeclaredField("secret");
        secret.setAccessible(true);
        secret.set(signer, Base64.getEncoder().encodeToString(key));
        return signer;
    }
}
