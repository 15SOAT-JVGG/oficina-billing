package br.com.fiap.postech.soat16.billing.catalog.application.port.out;

import java.util.UUID;

import io.smallrye.mutiny.Uni;

@FunctionalInterface
public interface PartCreatedEventPort {
    Uni<Void> publishCreated(UUID partId, String name, String unit);
}
