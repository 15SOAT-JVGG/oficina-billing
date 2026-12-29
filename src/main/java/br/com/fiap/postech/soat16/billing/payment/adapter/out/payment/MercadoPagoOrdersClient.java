package br.com.fiap.postech.soat16.billing.payment.adapter.out.payment;

import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.HeaderParam;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;

import org.eclipse.microprofile.rest.client.inject.RegisterRestClient;

import io.smallrye.mutiny.Uni;

/** Cliente HTTP da API de Orders; URL e timeouts em {@code quarkus.rest-client.mercado-pago}. */
@RegisterRestClient(configKey = "mercado-pago")
@Consumes(MediaType.APPLICATION_JSON)
@Produces(MediaType.APPLICATION_JSON)
public interface MercadoPagoOrdersClient {
    @POST
    @Path("/v1/orders")
    Uni<MercadoPagoOrderResponse> create(@HeaderParam("Authorization") String authorization,
            @HeaderParam("X-Idempotency-Key") String idempotencyKey, MercadoPagoOrderRequest order);

    @GET
    @Path("/v1/orders/{id}")
    Uni<MercadoPagoOrderResponse> find(@HeaderParam("Authorization") String authorization,
            @PathParam("id") String orderId);
}
