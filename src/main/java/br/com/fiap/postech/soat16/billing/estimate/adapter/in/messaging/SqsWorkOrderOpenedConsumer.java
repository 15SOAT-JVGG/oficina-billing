package br.com.fiap.postech.soat16.billing.estimate.adapter.in.messaging;

import java.util.Optional;

import jakarta.enterprise.context.ApplicationScoped;

import org.eclipse.microprofile.config.inject.ConfigProperty;

import com.fasterxml.jackson.databind.ObjectMapper;

import br.com.fiap.postech.soat16.billing.estimate.application.EstimateCreationService;
import br.com.fiap.postech.soat16.billing.shared.adapter.SqsQueuePoller;

import io.quarkus.logging.Log;
import io.quarkus.scheduler.Scheduled;
import io.smallrye.mutiny.Uni;
import lombok.RequiredArgsConstructor;

@ApplicationScoped
@RequiredArgsConstructor
public class SqsWorkOrderOpenedConsumer {

    private final WorkOrderOpenedDecoder decoder;
    private final EstimateCreationService workflow;
    private final ReservationResultDecoder reservationDecoder;
    private final br.com.fiap.postech.soat16.billing.estimate.application.EstimateReservationService reservationWorkflow;
    private final SqsQueuePoller poller;
    private final ObjectMapper mapper = new ObjectMapper();

    @ConfigProperty(name = "app.events.aws.sqs-queue-url")
    Optional<String> queueUrl;

    @Scheduled(every = "${app.events.aws.poll-interval:2s}",
            concurrentExecution = Scheduled.ConcurrentExecution.SKIP)
    Uni<Void> scheduledPoll() {
        if (queueUrl.filter(value -> !value.isBlank()).isEmpty()) {
            return Uni.createFrom().voidItem();
        }
        return pollOnce().onFailure().invoke(error -> Log.error("Billing SQS consumer failed; message will retry", error))
                .onFailure().recoverWithNull().replaceWithVoid();
    }

    public Uni<Void> pollOnce() {
        if (queueUrl.filter(value -> !value.isBlank()).isEmpty()) {
            return Uni.createFrom().voidItem();
        }
        return poller.poll(queueUrl.orElseThrow(), this::processEvent);
    }

    Uni<?> processEvent(String body, String traceparent) {
        try {
            String eventType = mapper.readTree(body).path("type").asText();
            if ("parts.reserved".equals(eventType) || "parts.reservation-failed".equals(eventType)) {
                return reservationWorkflow.process(reservationDecoder.decode(body, traceparent));
            }
            return workflow.process(decoder.decode(body, traceparent));
        } catch (java.io.IOException | IllegalArgumentException exception) {
            return Uni.createFrom().failure(exception);
        }
    }

}
