package br.com.fiap.postech.soat16.billing.estimate.adapter.out.messaging;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.Alternative;

import io.quarkus.mailer.Mail;
import io.quarkus.mailer.reactive.ReactiveMailer;
import io.smallrye.mutiny.Uni;

@Alternative
@ApplicationScoped
public class FailingReactiveMailer implements ReactiveMailer {
    private static volatile boolean fail = true;

    public static void setFailing(boolean value) {
        fail = value;
    }

    @Override
    public Uni<Void> send(Mail... mails) {
        return fail ? Uni.createFrom().failure(new IllegalStateException("simulated SMTP failure"))
                : Uni.createFrom().voidItem();
    }
}
