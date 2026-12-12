package com.ourcar.payment.payment.core.event;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record PaymentMessage(UUID messageId, UUID sagaId, UUID correlationId, UUID orderId, UUID paymentId,
                             long version, Payload payload) {
    public sealed interface Payload permits Create, Cancel {}

    public record Create(UUID buyerId, String buyerEmail, BigDecimal amount, Instant expiresAt) implements Payload {
        @Override public String toString() { return "Create[REDACTED]"; }
    }

    public record Cancel(Reason reason) implements Payload {}

    public enum Reason { CUSTOMER_CANCELED, PAYMENT_DECLINED, PAYMENT_EXPIRED, LATE_APPROVAL }
}
