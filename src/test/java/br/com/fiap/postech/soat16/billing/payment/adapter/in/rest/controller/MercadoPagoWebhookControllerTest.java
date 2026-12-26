package br.com.fiap.postech.soat16.billing.payment.adapter.in.rest.controller;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import br.com.fiap.postech.soat16.billing.payment.adapter.in.rest.webhook.MercadoPagoSignatureVerifier;
import br.com.fiap.postech.soat16.billing.payment.application.PaymentReconciliationService;

import io.smallrye.mutiny.Uni;

@ExtendWith(MockitoExtension.class)
@DisplayName("MercadoPagoWebhookController — notificação de order")
class MercadoPagoWebhookControllerTest {
    @Mock MercadoPagoSignatureVerifier signatures;
    @Mock PaymentReconciliationService reconciliation;
    @InjectMocks MercadoPagoWebhookController controller;

    @Test
    @DisplayName("assinatura válida reconcilia a order pelo id em maiúsculas")
    void reconcilesSignedNotification() {
        when(signatures.isValid("signature", "request", "ord01")).thenReturn(true);
        when(reconciliation.reconcileOrder("ORD01")).thenReturn(Uni.createFrom().voidItem());

        assertEquals(200, controller.receive("signature", "request", "ord01").await().indefinitely().getStatus());
        verify(reconciliation).reconcileOrder("ORD01");
    }

    @Test
    @DisplayName("assinatura inválida responde 401 sem reconciliar")
    void refusesUnsignedNotification() {
        assertEquals(401, controller.receive("signature", "request", "ORD01").await().indefinitely().getStatus());
        verifyNoInteractions(reconciliation);
    }
}
