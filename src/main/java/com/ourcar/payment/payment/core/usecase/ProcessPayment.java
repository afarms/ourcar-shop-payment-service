package com.ourcar.payment.payment.core.usecase;

import com.ourcar.payment.payment.core.entity.Payment;
import com.ourcar.payment.payment.core.event.GatewayEvent;
import com.ourcar.payment.payment.core.event.PaymentEvent;
import com.ourcar.payment.payment.core.event.PaymentMessage;
import com.ourcar.payment.payment.core.exception.PaymentConflict;
import com.ourcar.payment.payment.core.exception.PaymentNotFound;
import com.ourcar.payment.payment.core.gateway.PaymentGateway;
import com.ourcar.payment.payment.core.gateway.PaymentMessages;
import com.ourcar.payment.payment.core.usecase.inputport.PaymentOperations;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Map;
import java.util.UUID;

import static com.ourcar.payment.payment.core.event.PaymentEvent.Destination.*;

public final class ProcessPayment implements PaymentOperations {
    private final PaymentGateway payments;
    private final PaymentMessages messages;
    private final Clock clock;
    private final URI baseUrl;

    public ProcessPayment(PaymentGateway payments, PaymentMessages messages, Clock clock, URI baseUrl) {
        this.payments = payments;
        this.messages = messages;
        this.clock = clock;
        this.baseUrl = baseUrl;
    }

    @Override
    public void handle(PaymentMessage command) {
        if (!messages.claimCommand(command.messageId())) {
            return;
        }
        var payment = payments.lockOrInsert(Payment.placeholder(command));
        payment.checkBinding(command);
        var now = clock.instant();
        switch (command.payload()) {
            case PaymentMessage.Create create -> create(command, payment, create, now);
            case PaymentMessage.Cancel ignored -> {
                if (command.version() >= payment.cancelVersion()
                        && (payment.details() == null || command.version() >= payment.details().creationVersion())) {
                    var canceled = payment.cancel(command.version(), now);
                    payments.update(canceled);
                    emit(canceled, command.version(), now, "SagaActionApplied", ORCHESTRATOR,
                            Map.of("orderId", payment.orderId(), "appliedMessageId", command.messageId(),
                                    "action", "CancelPayment", "result", canceled.cancelResult().name()));
                }
            }
        }
    }

    private void create(PaymentMessage command, Payment payment, PaymentMessage.Create input, Instant now) {
        if (payment.cancelVersion() > 0 || payment.details() != null) {
            return;
        }
        var code = "MOCK-" + payment.id().toString().replace("-", "");
        var url = baseUrl.resolve(code).toString();
        var details = new Payment.Details(input.buyerId(), input.buyerEmail(), input.amount(), code, url,
                input.expiresAt(), command.version());
        payments.update(payment.create(details));
        emit(payment, command.version(), now, "SendEmail", NOTIFICATION,
                Map.of("orderId", payment.orderId(), "buyerId", input.buyerId(), "buyerEmail", input.buyerEmail(),
                        "template", "PAYMENT_CODE", "templateData", Map.of("paymentId", payment.id(),
                                "paymentCode", code, "paymentUrl", url, "expiresAt", input.expiresAt().toString())));
    }

    @Override
    public void accept(GatewayEvent event) {
        var now = clock.instant();
        if (event.occurredAt().isAfter(now)) {
            throw new PaymentConflict("PAYMENT_EVENT_IN_FUTURE");
        }
        if (!messages.claimWebhook(event.eventId(), fingerprint(event))) {
            return;
        }
        var payment = payments.lockById(event.paymentId()).orElseThrow(PaymentNotFound::new);
        var updated = payment.apply(event, now);
        if (updated == payment) {
            return;
        }
        payments.update(updated);
        var version = payment.details().creationVersion();
        if (event.outcome() == GatewayEvent.Outcome.APPROVED) {
            emit(payment, version, now, "PaymentApproved", ORCHESTRATOR,
                    Map.of("orderId", payment.orderId(), "paymentId", payment.id(),
                            "amount", payment.details().amount().toPlainString(), "currency", "BRL",
                            "approvedAt", event.occurredAt().toString()));
        } else {
            emit(payment, version, now, "PaymentFailed", ORCHESTRATOR,
                    Map.of("orderId", payment.orderId(), "paymentId", payment.id(),
                            "reason", "PAYMENT_DECLINED", "failedAt", event.occurredAt().toString()));
        }
    }

    private String fingerprint(GatewayEvent event) {
        var normalized = event.paymentId() + "|" + event.outcome() + "|" + event.amount().toPlainString()
                + "|" + event.occurredAt();
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(normalized.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 unavailable.", exception);
        }
    }

    private void emit(Payment payment, long version, Instant time, String type, PaymentEvent.Destination destination,
                      Map<String, Object> payload) {
        messages.enqueue(new PaymentEvent(UUID.randomUUID(), payment.sagaId(), payment.correlationId(), version,
                time, type, destination, payload));
    }
}
