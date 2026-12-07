package br.com.fiap.postech.soat16.billing.payment.application.port.out;

import java.util.UUID;

import io.smallrye.mutiny.Uni;

@FunctionalInterface
public interface PaymentInboxPort {
    Uni<Boolean> claim(UUID eventId, UUID workOrderId, String eventType);
}
