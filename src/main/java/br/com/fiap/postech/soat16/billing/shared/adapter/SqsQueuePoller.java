package br.com.fiap.postech.soat16.billing.shared.adapter;

import java.net.URI;
import java.util.Optional;
import java.util.function.BiFunction;

import jakarta.annotation.PreDestroy;
import jakarta.enterprise.context.ApplicationScoped;

import org.eclipse.microprofile.config.inject.ConfigProperty;

import io.quarkus.logging.Log;
import io.smallrye.mutiny.Uni;
import io.vertx.core.Vertx;
import lombok.RequiredArgsConstructor;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.sqs.SqsAsyncClient;
import software.amazon.awssdk.services.sqs.model.ChangeMessageVisibilityRequest;
import software.amazon.awssdk.services.sqs.model.DeleteMessageRequest;
import software.amazon.awssdk.services.sqs.model.Message;
import software.amazon.awssdk.services.sqs.model.MessageSystemAttributeName;
import software.amazon.awssdk.services.sqs.model.ReceiveMessageRequest;

/** Compartilha apenas o transporte SQS entre adaptadores de entrada independentes. */
@ApplicationScoped
@RequiredArgsConstructor
public class SqsQueuePoller {
    @ConfigProperty(name = "app.events.aws.endpoint")
    Optional<String> endpoint;
    @ConfigProperty(name = "app.events.aws.region", defaultValue = "us-east-1")
    String region;
    @ConfigProperty(name = "app.events.aws.access-key-id")
    Optional<String> accessKeyId;
    @ConfigProperty(name = "app.events.aws.secret-access-key")
    Optional<String> secretAccessKey;
    @ConfigProperty(name = "app.events.aws.session-token")
    Optional<String> sessionToken;

    private final EventTracing tracing;

    volatile SqsAsyncClient client;

    public Uni<Void> poll(String queue, BiFunction<String, String, Uni<?>> handler) {
        var request = ReceiveMessageRequest.builder().queueUrl(queue).maxNumberOfMessages(1)
                .waitTimeSeconds(1).messageAttributeNames("All")
                .messageSystemAttributeNames(MessageSystemAttributeName.APPROXIMATE_RECEIVE_COUNT).build();
        var context = Vertx.currentContext();
        return Uni.createFrom().completionStage(() -> client().receiveMessage(request))
                .emitOn(task -> context.runOnContext(ignored -> task.run()))
                .flatMap(response -> {
                    if (response.messages().isEmpty()) {
                        return Uni.createFrom().voidItem();
                    }
                    var message = response.messages().getFirst();
                    String traceparent = Optional.ofNullable(message.messageAttributes().get("traceparent"))
                            .map(attribute -> attribute.stringValue()).orElse(null);
                    var span = tracing.startConsumer(message.body(), traceparent);
                    return Uni.createFrom().deferred(() -> handler.apply(message.body(),
                                    EventTracing.traceparent(span, traceparent)).replaceWithVoid())
                            .onTermination().invoke((ignored, failure, cancelled) ->
                                    tracing.end(span, message.body(), failure))
                            .chain(() -> Uni.createFrom().completionStage(() -> client().deleteMessage(
                                    DeleteMessageRequest.builder().queueUrl(queue)
                                            .receiptHandle(message.receiptHandle()).build())))
                            .replaceWithVoid()
                            .onFailure().call(error -> retry(queue, message, error));
                });
    }

    private Uni<Void> retry(String queue, Message message, Throwable error) {
        String receiveCount = message.attributes().get(MessageSystemAttributeName.APPROXIMATE_RECEIVE_COUNT);
        int delay = SqsRetryPolicy.visibilitySeconds(receiveCount);
        Log.errorf(error, "Billing SQS event failed; retry scheduled in %d seconds", delay);
        return Uni.createFrom().completionStage(() -> client().changeMessageVisibility(
                ChangeMessageVisibilityRequest.builder().queueUrl(queue).receiptHandle(message.receiptHandle())
                        .visibilityTimeout(delay).build())).replaceWithVoid();
    }

    public Uni<Void> pollConfigured(Optional<String> queueUrl, BiFunction<String, String, Uni<?>> handler) {
        if (queueUrl.filter(value -> !value.isBlank()).isEmpty()) {
            return Uni.createFrom().voidItem();
        }
        return poll(queueUrl.orElseThrow(), handler);
    }

    public Uni<Void> scheduledPoll(Optional<String> queueUrl, BiFunction<String, String, Uni<?>> handler,
            String failureMessage) {
        return pollConfigured(queueUrl, handler)
                .onFailure().invoke(error -> Log.error(failureMessage, error))
                .onFailure().recoverWithNull().replaceWithVoid();
    }

    private synchronized SqsAsyncClient client() {
        if (client == null) {
            var builder = SqsAsyncClient.builder().region(Region.of(region));
            AwsCredentialsProviderFactory.create(accessKeyId, secretAccessKey, sessionToken)
                    .ifPresent(builder::credentialsProvider);
            endpoint.filter(value -> !value.isBlank()).ifPresent(value -> builder.endpointOverride(URI.create(value)));
            client = builder.build();
        }
        return client;
    }

    @PreDestroy
    void close() {
        if (client != null) {
            client.close();
        }
    }
}
