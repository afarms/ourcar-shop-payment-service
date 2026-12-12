package com.ourcar.payment.payment.infrastructure.messaging;

import com.ourcar.payment.payment.core.event.PaymentEvent.Destination;
import com.ourcar.payment.payment.infrastructure.persistence.repository.JdbcPaymentMessageRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;
import software.amazon.awssdk.services.sqs.SqsClient;

@Component
@Profile("prod")
class PaymentOutboxPublisher {
    private static final Logger LOG = LoggerFactory.getLogger(PaymentOutboxPublisher.class);
    private final SqsClient sqs;
    private final JdbcPaymentMessageRepository repository;
    private final TransactionTemplate transactions;
    private final String orchestratorQueue;
    private final String notificationQueue;

    PaymentOutboxPublisher(SqsClient sqs, JdbcPaymentMessageRepository repository, TransactionTemplate transactions,
                           @Value("${payment.aws.orchestrator-queue-url}") String orchestratorQueue,
                           @Value("${payment.aws.notification-queue-url}") String notificationQueue) {
        this.sqs = sqs;
        this.repository = repository;
        this.transactions = transactions;
        this.orchestratorQueue = orchestratorQueue;
        this.notificationQueue = notificationQueue;
    }

    @Scheduled(fixedDelay = 1000)
    void publish() {
        try {
            for (int sent = 0; sent < 10; sent++) {
                if (!Boolean.TRUE.equals(transactions.execute(status -> publishNext()))) {
                    return;
                }
            }
        } catch (RuntimeException exception) {
            LOG.warn("Payment outbox send will retry. errorType={}", exception.getClass().getSimpleName());
        }
    }

    private boolean publishNext() {
        var result = repository.lockNext();
        if (result.isEmpty()) {
            return false;
        }
        var message = result.orElseThrow();
        var queue = switch (Destination.valueOf(message.destination())) {
            case ORCHESTRATOR -> orchestratorQueue;
            case NOTIFICATION -> notificationQueue;
        };
        sqs.sendMessage(request -> request.queueUrl(queue).messageBody(message.body()));
        repository.markPublished(message.id());
        return true;
    }
}
