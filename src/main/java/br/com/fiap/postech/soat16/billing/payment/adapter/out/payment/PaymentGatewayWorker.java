package br.com.fiap.postech.soat16.billing.payment.adapter.out.payment;

import jakarta.enterprise.context.ApplicationScoped;

import br.com.fiap.postech.soat16.billing.payment.application.PaymentService;
import br.com.fiap.postech.soat16.billing.payment.application.port.out.PaymentGatewayPort;

import io.quarkus.logging.Log;
import io.quarkus.scheduler.Scheduled;
import io.smallrye.mutiny.Uni;
import lombok.RequiredArgsConstructor;

@ApplicationScoped
@RequiredArgsConstructor
public class PaymentGatewayWorker {
    private final PaymentService payments;
    private final PaymentGatewayPort gateway;

    @Scheduled(every = "${app.payment.poll-interval:2s}", concurrentExecution = Scheduled.ConcurrentExecution.SKIP)
    Uni<Void> scheduledPoll() {
        return processNextBatch();
    }

    public Uni<Void> processNextBatch() {
        return payments.leasePending(10).flatMap(charges -> Uni.join().all(charges.stream().map(charge ->
                gateway.charge(charge.id(), charge.workOrderId(), charge.amount(), charge.currency(),
                        charge.idempotencyKey())
                        .flatMap(outcome -> payments.recordOutcome(charge.id(), outcome, charge.traceparent()))
                        .onFailure().invoke(error -> Log.warnf(error,
                                "Fake payment attempt remains pending for work order %s", charge.workOrderId()))
                        .onFailure().recoverWithNull()).toList()).andFailFast()).replaceWithVoid();
    }
}
