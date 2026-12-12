package com.ourcar.payment.payment.infrastructure.messaging;

import com.ourcar.payment.payment.interfaceadapter.controller.PaymentController;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import software.amazon.awssdk.services.sqs.SqsClient;

@Component
@Profile("prod")
class PaymentSqsConsumer {
    private static final Logger LOG = LoggerFactory.getLogger(PaymentSqsConsumer.class);
    private final SqsClient sqs;
    private final PaymentController controller;
    private final PaymentEnvelopeCodec codec;
    private final String queueUrl;

    PaymentSqsConsumer(SqsClient sqs, PaymentController controller, PaymentEnvelopeCodec codec,
                         @Value("${payment.aws.command-queue-url}") String queueUrl) {
        this.sqs = sqs;
        this.controller = controller;
        this.codec = codec;
        this.queueUrl = queueUrl;
    }

    @Scheduled(fixedDelay = 1000)
    void poll() {
        try {
            var response = sqs.receiveMessage(request -> request.queueUrl(queueUrl)
                    .waitTimeSeconds(10).maxNumberOfMessages(1));
            for (var message : response.messages()) {
                try {
                    controller.command(codec.readCommand(message.body()));
                    sqs.deleteMessage(request -> request.queueUrl(queueUrl).receiptHandle(message.receiptHandle()));
                } catch (RuntimeException exception) {
                    LOG.warn("Payment command will be retried. messageId={}, error={}",
                            message.messageId(), exception.getClass().getSimpleName());
                }
            }
        } catch (RuntimeException exception) {
            LOG.warn("Payment SQS receive failed. error={}", exception.getClass().getSimpleName());
        }
    }
}
