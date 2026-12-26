package br.com.fiap.postech.soat16.billing.payment.adapter.out.payment;

import jakarta.enterprise.context.ApplicationScoped;

import br.com.fiap.postech.soat16.billing.payment.application.PaymentReconciliationService;
import br.com.fiap.postech.soat16.billing.payment.application.PaymentService;

import io.quarkus.logging.Log;
import io.quarkus.scheduler.Scheduled;
import io.smallrye.mutiny.Uni;
import lombok.RequiredArgsConstructor;

@ApplicationScoped
@RequiredArgsConstructor
public class PaymentGatewayWorker {
    private final PaymentService payments;
    private final PaymentReconciliationService reconciliation;

    @Scheduled(every = "${app.payment.poll-interval:2s}", concurrentExecution = Scheduled.ConcurrentExecution.SKIP)
    Uni<Void> scheduledPoll() {
        return processNextBatch();
    }

    public Uni<Void> processNextBatch() {
        return payments.leasePending(10).flatMap(charges -> Uni.join().all(charges.stream().map(charge ->
                reconciliation.advance(charge)
                        .onFailure().invoke(error -> Log.warnf(error,
                                "Payment attempt remains pending for work order %s", charge.workOrderId()))
                        .onFailure().recoverWithNull()).toList()).andFailFast()).replaceWithVoid();
    }
}
