package br.com.fiap.postech.soat16.billing.estimate.adapter.in.rest.controller;

import java.util.UUID;

import jakarta.annotation.security.PermitAll;
import jakarta.annotation.security.RolesAllowed;
import jakarta.inject.Inject;
import jakarta.ws.rs.PATCH;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

import org.eclipse.microprofile.jwt.JsonWebToken;
import org.eclipse.microprofile.openapi.annotations.Operation;
import org.eclipse.microprofile.openapi.annotations.tags.Tag;

import br.com.fiap.postech.soat16.billing.estimate.application.EstimateDecisionService;

import io.smallrye.mutiny.Uni;

@Path("/v1")
@Produces(MediaType.APPLICATION_JSON)
@Tag(name = "Estimate decisions")
public class EstimateDecisionController {
    @Inject EstimateDecisionService decisions;
    @Inject JsonWebToken jwt;

    @POST
    @Path("/public/work-orders/estimate-decisions/{token}")
    @PermitAll
    @Operation(summary = "Consume a single-use estimate decision link")
    public Uni<Response> decideByToken(@PathParam("token") String token) {
        return decisions.decideByToken(token).map(EstimateDecisionController::response);
    }

    @PATCH
    @Path("/work-orders/{id}/estimate/{estimateId}/{action}")
    @RolesAllowed({"ADMIN", "MECHANIC"})
    @Operation(summary = "Approve or reject an estimate as an operator")
    public Uni<Response> decideAsOperator(@PathParam("id") UUID workOrderId,
            @PathParam("estimateId") UUID estimateId, @PathParam("action") String action) {
        return decisions.decide(workOrderId, estimateId, action, null).map(EstimateDecisionController::response);
    }

    @PATCH
    @Path("/me/work-orders/{id}/estimate/{estimateId}/{action}")
    @RolesAllowed("CUSTOMER")
    @Operation(summary = "Approve or reject an owned estimate")
    public Uni<Response> decideAsCustomer(@PathParam("id") UUID workOrderId,
            @PathParam("estimateId") UUID estimateId, @PathParam("action") String action) {
        UUID customerId;
        try { customerId = UUID.fromString(jwt.getSubject()); }
        catch (IllegalArgumentException exception) { return Uni.createFrom().item(Response.status(403).build()); }
        return decisions.decide(workOrderId, estimateId, action, customerId)
                .map(EstimateDecisionController::response);
    }

    private static Response response(int status) { return Response.status(status).build(); }
}
