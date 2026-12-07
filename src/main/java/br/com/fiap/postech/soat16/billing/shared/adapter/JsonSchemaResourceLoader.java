package br.com.fiap.postech.soat16.billing.shared.adapter;

import java.io.IOException;
import java.io.InputStream;

import com.networknt.schema.JsonSchema;
import com.networknt.schema.JsonSchemaFactory;
import com.networknt.schema.SchemaValidatorsConfig;

public final class JsonSchemaResourceLoader {
    private JsonSchemaResourceLoader() { }

    public static JsonSchema load(Class<?> resourceOwner, JsonSchemaFactory factory, SchemaValidatorsConfig config,
            String name, String context) {
        try (InputStream input = resourceOwner.getResourceAsStream("/events/v1/%s.schema.json".formatted(name))) {
            if (input == null) {
                throw new IllegalStateException("Missing %s schema: %s".formatted(context, name));
            }
            return factory.getSchema(input, config);
        } catch (IOException exception) {
            throw new IllegalStateException("Unable to load %s schema: %s".formatted(context, name), exception);
        }
    }
}
