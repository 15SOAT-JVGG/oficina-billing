package br.com.fiap.postech.soat16.billing.payment.adapter.in.messaging;

import java.util.Optional;

import jakarta.enterprise.context.ApplicationScoped;

import org.eclipse.microprofile.config.inject.ConfigProperty;

import com.fasterxml.jackson.databind.ObjectMapper;

import br.com.fiap.postech.soat16.billing.payment.application.PaymentService;
import br.com.fiap.postech.soat16.billing.shared.adapter.SqsQueuePoller;

import io.quarkus.logging.Log;
import io.quarkus.scheduler.Scheduled;
import io.smallrye.mutiny.Uni;
import lombok.RequiredArgsConstructor;

@ApplicationScoped
@RequiredArgsConstructor
public class ExecutionCompletedSqsConsumer {
    private final ExecutionCompletedDecoder decoder;
    private final PaymentService payments;
    private final SqsQueuePoller poller;
    private final ObjectMapper mapper = new ObjectMapper();

    @ConfigProperty(name = "app.payment.sqs-queue-url")
    Optional<String> queueUrl;
    @Scheduled(every = "${app.events.aws.poll-interval:2s}", concurrentExecution = Scheduled.ConcurrentExecution.SKIP)
    Uni<Void> scheduledPoll() {
        if (queueUrl.filter(value -> !value.isBlank()).isEmpty()) {
            return Uni.createFrom().voidItem();
        }
        return pollOnce().onFailure().invoke(error -> Log.error("Billing payment SQS consumer failed; message will retry", error))
                .onFailure().recoverWithNull().replaceWithVoid();
    }

    public Uni<Void> pollOnce() {
        if (queueUrl.filter(value -> !value.isBlank()).isEmpty()) {
            return Uni.createFrom().voidItem();
        }
        return poller.poll(queueUrl.orElseThrow(), this::processEvent);
    }

    Uni<Boolean> processEvent(String body, String traceparent) {
        try {
            if (!"execution.completed".equals(mapper.readTree(body).path("type").asText())) {
                return Uni.createFrom().failure(new IllegalArgumentException("Unsupported payment input event"));
            }
            return payments.processExecutionCompleted(decoder.decode(body, traceparent));
        } catch (java.io.IOException | IllegalArgumentException exception) {
            return Uni.createFrom().failure(exception);
        }
    }

}
