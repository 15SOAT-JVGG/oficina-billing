package br.com.fiap.postech.soat16.billing.payment.adapter.in.messaging;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.ObjectMapper;

@DisplayName("ExecutionCompletedDecoder — contrato de conclusão")
class ExecutionCompletedDecoderTest {
    private ExecutionCompletedDecoder decoder;

    @BeforeEach
    void setUp() {
        decoder = new ExecutionCompletedDecoder();
        decoder.initialize();
    }

    @Test
    @DisplayName("decodifica valor final e mantém traceparent")
    void decodesFinalAmount() throws Exception {
        String body = Files.readString(Path.of("docs/events/v1/execution-completed.example.json"));
        var command = decoder.decode(body, "00-trace");
        assertEquals("125.5", command.finalAmount().toPlainString());
        assertEquals("00-trace", command.traceparent());
    }

    @Test
    @DisplayName("aceita total do orçamento como valor quando o evento omite finalAmount")
    void allowsMissingFinalAmount() throws Exception {
        var event = new ObjectMapper().readTree(Files.readString(Path.of("docs/events/v1/execution-completed.example.json")));
        ((com.fasterxml.jackson.databind.node.ObjectNode) event.path("data")).remove("finalAmount");
        String body = new ObjectMapper().writeValueAsString(event);
        assertNull(decoder.decode(body, null).finalAmount());
    }

    @Test
    @DisplayName("rejeita evento fora do schema")
    void rejectsInvalidEvent() {
        assertThrows(IllegalArgumentException.class, () -> decoder.decode("{}", null));
        assertThrows(IllegalArgumentException.class, () -> decoder.decode("null", null));
        assertThrows(IllegalArgumentException.class, () -> decoder.decode("not-json", null));
    }
}
