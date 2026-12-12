package com.ourcar.payment.payment.core.usecase;

import com.ourcar.payment.payment.core.entity.Payment;
import com.ourcar.payment.payment.core.event.GatewayEvent;
import com.ourcar.payment.payment.core.event.PaymentEvent;
import com.ourcar.payment.payment.core.event.PaymentMessage;
import com.ourcar.payment.payment.core.gateway.PaymentGateway;
import com.ourcar.payment.payment.core.gateway.PaymentMessages;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.math.BigDecimal;
import java.net.URI;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class ProcessPaymentTest {
    private static final String EMAIL = "private-buyer@example.com";
    private final Instant now = Instant.parse("2026-12-09T15:00:00Z");
    private final PaymentGateway payments = mock(PaymentGateway.class);
    private final PaymentMessages messages = mock(PaymentMessages.class);
    private final ProcessPayment service = new ProcessPayment(payments, messages, Clock.fixed(now, ZoneOffset.UTC),
            URI.create("https://payments.example.com/p/"));
    private final PaymentMessage create = new PaymentMessage(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
            UUID.randomUUID(), UUID.randomUUID(), 2, new PaymentMessage.Create(UUID.randomUUID(), EMAIL,
                    new BigDecimal("125.00"), now.plusSeconds(600)));

    @Test
    void emitsNotificationWithRecipientAndRedactsDiagnosticRepresentations() {
        //arrange
        when(messages.claimCommand(create.messageId())).thenReturn(true);
        when(payments.lockOrInsert(any())).thenReturn(Payment.placeholder(create));
        var event = ArgumentCaptor.forClass(PaymentEvent.class);
        var saved = ArgumentCaptor.forClass(Payment.class);

        //act
        service.handle(create);

        //verify
        verify(messages).enqueue(event.capture());
        verify(payments).update(saved.capture());

        //assert
        assertThat(event.getValue().type()).isEqualTo("SendEmail");
        assertThat(event.getValue().payload()).containsEntry("buyerEmail", EMAIL);
        assertThat(saved.getValue().status()).isEqualTo(Payment.Status.PENDING);
        assertThat(saved.getValue().details().code()).startsWith("MOCK-");
        assertThat(create.toString() + event.getValue() + saved.getValue() + saved.getValue().details())
                .doesNotContain(EMAIL, saved.getValue().details().code());
    }

    @Test
    void approvalAtDeadlineIsRefundedAndPublishedForReconciliation() {
        //arrange
        var input = (PaymentMessage.Create) create.payload();
        var row = Payment.placeholder(create).create(new Payment.Details(input.buyerId(), EMAIL, input.amount(),
                "code", "https://payments.example.com/p/code", now, create.version()));
        var approval = new GatewayEvent(UUID.randomUUID(), row.id(), GatewayEvent.Outcome.APPROVED, input.amount(), now);
        when(messages.claimWebhook(eq(approval.eventId()), anyString())).thenReturn(true);
        when(payments.lockById(row.id())).thenReturn(Optional.of(row));

        //act
        service.accept(approval);

        //verify
        verify(payments).update(argThat(updated -> updated.status() == Payment.Status.REFUNDED
                && updated.refundedAt().equals(now)));
        verify(messages).enqueue(argThat(event -> event.type().equals("PaymentApproved")
                && event.version() == create.version()));
    }

    @Test
    void repeatedCommandStopsBeforeOpeningAnotherPayment() {
        //arrange
        when(messages.claimCommand(create.messageId())).thenReturn(false);

        //act
        service.handle(create);

        //verify
        verifyNoInteractions(payments);
        verify(messages, never()).enqueue(any());
    }
}
