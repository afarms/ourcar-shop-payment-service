package com.ourcar.payment.payment.infrastructure.messaging;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ourcar.payment.payment.interfaceadapter.controller.PaymentController;
import com.ourcar.payment.payment.infrastructure.persistence.repository.JdbcPaymentMessageRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;
import software.amazon.awssdk.services.sqs.SqsClient;
import software.amazon.awssdk.services.sqs.model.*;

import java.util.UUID;
import java.util.ArrayList;
import java.util.Optional;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(OutputCaptureExtension.class)
class PaymentTransportTest {
    @Test
    void retriesTheSameNotificationAndRoutesTheFollowingOrchestratorEvent(CapturedOutput logs) {
        //arrange
        var sqs = mock(SqsClient.class);
        var repository = mock(JdbcPaymentMessageRepository.class);
        var transactions = mock(PlatformTransactionManager.class);
        when(transactions.getTransaction(any())).thenAnswer(call -> new SimpleTransactionStatus());
        var email = "private@example.com";
        var notification = new JdbcPaymentMessageRepository.Pending(UUID.randomUUID(), "NOTIFICATION", email);
        var approval = new JdbcPaymentMessageRepository.Pending(UUID.randomUUID(), "ORCHESTRATOR", "approval");
        when(repository.lockNext()).thenReturn(Optional.of(notification)).thenReturn(Optional.of(notification))
                .thenReturn(Optional.of(approval)).thenReturn(Optional.empty());
        var sends = new ArrayList<SendMessageRequest>();
        when(sqs.sendMessage(org.mockito.ArgumentMatchers.<Consumer<SendMessageRequest.Builder>>any())).thenAnswer(call -> {
            var builder = SendMessageRequest.builder();
            call.<Consumer<SendMessageRequest.Builder>>getArgument(0).accept(builder);
            sends.add(builder.build());
            if (sends.size() == 1) {
                throw new IllegalStateException(email);
            }
            return SendMessageResponse.builder().build();
        });
        var publisher = new PaymentOutboxPublisher(sqs, repository, new TransactionTemplate(transactions),
                "orchestrator-queue", "notification-queue");

        //act
        publisher.publish();
        publisher.publish();

        //assert
        assertThat(sends).extracting(SendMessageRequest::queueUrl)
                .containsExactly("notification-queue", "notification-queue", "orchestrator-queue");
        assertThat(sends.get(0)).isEqualTo(sends.get(1));
        assertThat(logs.getAll()).contains("Payment outbox send will retry").doesNotContain(email);

        //verify
        verify(transactions).rollback(any());
        verify(repository).markPublished(notification.id());
        verify(repository).markPublished(approval.id());
    }

    @Test
    void failedProcessingDoesNotAcknowledgeOrExposeRecipient(CapturedOutput logs) {
        //arrange
        var email = "private-buyer@example.com";
        var sqs = mock(SqsClient.class);
        var payments = mock(PaymentController.class);
        var codec = new PaymentEnvelopeCodec(new ObjectMapper());
        var body = """
                {"schemaVersion":1,"messageId":"%s","sagaId":"%s","correlationId":"%s","sagaVersion":2,
                 "commandType":"CreatePayment","source":"ourcar-shop-orchestrator","timestamp":"2026-12-09T15:00:00Z",
                 "payload":{"orderId":"%s","paymentId":"%s","buyerId":"%s","buyerEmail":"%s",
                 "amount":"125.00","currency":"BRL","expiresAt":"2026-12-09T15:30:00Z"}}
                """.formatted(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                UUID.randomUUID(), UUID.randomUUID(), email);
        var message = Message.builder().messageId("sqs-id").receiptHandle("receipt").body(body).build();
        when(sqs.receiveMessage(org.mockito.ArgumentMatchers.<Consumer<ReceiveMessageRequest.Builder>>any()))
                .thenReturn(ReceiveMessageResponse.builder().messages(message).build());
        doThrow(new IllegalStateException(email)).when(payments).command(any());
        var consumer = new PaymentSqsConsumer(sqs, payments, codec, "payment-queue");

        //act
        consumer.poll();

        //assert
        assertThat(logs.getAll()).contains("IllegalStateException").doesNotContain(email);

        //verify
        verify(payments).command(any());
        verify(sqs, never()).deleteMessage(org.mockito.ArgumentMatchers.<Consumer<DeleteMessageRequest.Builder>>any());
    }
}
