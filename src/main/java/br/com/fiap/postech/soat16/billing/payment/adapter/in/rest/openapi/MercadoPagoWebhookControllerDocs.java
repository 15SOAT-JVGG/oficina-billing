package br.com.fiap.postech.soat16.billing.payment.adapter.in.rest.openapi;

import jakarta.ws.rs.HeaderParam;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.Response;

import org.eclipse.microprofile.openapi.annotations.Operation;
import org.eclipse.microprofile.openapi.annotations.responses.APIResponse;
import org.eclipse.microprofile.openapi.annotations.tags.Tag;

import io.smallrye.mutiny.Uni;

@Path(MercadoPagoWebhookControllerDocs.PATH)
@Tag(name = "Payments", description = "Mercado Pago payment notifications")
@FunctionalInterface
public interface MercadoPagoWebhookControllerDocs {

    String PATH = "/v1/public/payments/mercado-pago/webhook";

    @POST
    @Operation(
            summary = "Receive a Mercado Pago order notification",
            description = "Authenticated by the x-signature HMAC, not by JWT. The body is ignored: the order is always "
                    + "fetched from Mercado Pago before a payment is accepted.")
    @APIResponse(responseCode = "200", description = "Notification acknowledged")
    @APIResponse(responseCode = "401", description = "Missing or invalid signature")
    @APIResponse(responseCode = "500", description = "The order could not be fetched; Mercado Pago must redeliver")
    Uni<Response> receive(@HeaderParam("x-signature") String signature, @HeaderParam("x-request-id") String requestId,
            @QueryParam("data.id") String orderId);
}
