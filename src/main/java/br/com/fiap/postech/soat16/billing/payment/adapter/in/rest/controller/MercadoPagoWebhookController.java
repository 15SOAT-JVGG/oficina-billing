package br.com.fiap.postech.soat16.billing.payment.adapter.in.rest.controller;

import java.util.Locale;

import jakarta.annotation.security.PermitAll;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.ws.rs.core.Response;

import br.com.fiap.postech.soat16.billing.payment.adapter.in.rest.openapi.MercadoPagoWebhookControllerDocs;
import br.com.fiap.postech.soat16.billing.payment.adapter.in.rest.webhook.MercadoPagoSignatureVerifier;
import br.com.fiap.postech.soat16.billing.payment.application.PaymentReconciliationService;

import io.quarkus.logging.Log;
import io.smallrye.mutiny.Uni;
import lombok.RequiredArgsConstructor;

/** Rota pública por decisão da spec #106: o Mercado Pago não tem JWT, quem autentica é a assinatura HMAC. */
@ApplicationScoped
@RequiredArgsConstructor
@PermitAll
public class MercadoPagoWebhookController implements MercadoPagoWebhookControllerDocs {
    private final MercadoPagoSignatureVerifier signatures;
    private final PaymentReconciliationService reconciliation;

    @Override
    public Uni<Response> receive(String signature, String requestId, String orderId) {
        if (!signatures.isValid(signature, requestId, orderId)) {
            Log.warn("Mercado Pago webhook refused: missing or invalid signature");
            return Uni.createFrom().item(Response.status(Response.Status.UNAUTHORIZED).build());
        }
        return reconciliation.reconcileOrder(orderId.toUpperCase(Locale.ROOT)).replaceWith(Response.ok().build());
    }
}
