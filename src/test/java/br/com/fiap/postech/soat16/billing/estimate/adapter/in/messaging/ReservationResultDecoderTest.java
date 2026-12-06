package br.com.fiap.postech.soat16.billing.estimate.adapter.in.messaging;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("ReservationResultDecoder — contratos do Execution")
class ReservationResultDecoderTest {
    private ReservationResultDecoder decoder;

    @BeforeEach
    void setUp() {
        decoder = new ReservationResultDecoder();
        decoder.init();
    }

    @Test
    @DisplayName("decodifica confirmação versionada")
    void decodesReserved() throws IOException {
        var command = decoder.decode(Files.readString(Path.of("docs/events/v1/parts-reserved.example.json")), "trace");
        assertEquals("parts.reserved", command.eventType());
        assertEquals(command.estimateId(), command.reservationId());
        assertEquals("trace", command.traceparent());
    }

    @Test
    @DisplayName("decodifica recusa com código e razão")
    void decodesFailure() throws IOException {
        var command = decoder.decode(Files.readString(Path.of("docs/events/v1/parts-reservation-failed.example.json")), null);
        assertEquals("parts.reservation-failed", command.eventType());
        assertEquals("INSUFFICIENT_STOCK", command.code());
        assertEquals("Insufficient stock for requested parts", command.message());
    }

    @Test
    @DisplayName("rejeita tipo e payload inválidos")
    void rejectsInvalidEvents() {
        assertThrows(IllegalArgumentException.class, () -> decoder.decode("{}", null));
        assertThrows(IllegalArgumentException.class, () -> decoder.decode("", null));
        assertThrows(IllegalArgumentException.class, () -> decoder.decode("null", null));
        assertThrows(IllegalArgumentException.class, () -> decoder.decode("not-json", null));
    }
}
