package com.ourcar.payment.payment.core.entity;

import com.ourcar.payment.payment.core.event.GatewayEvent;
import com.ourcar.payment.payment.core.event.PaymentMessage;
import com.ourcar.payment.payment.core.exception.PaymentConflict;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record Payment(
    UUID id, 
    UUID sagaId, 
    UUID correlationId, 
    UUID orderId, 
    Details details, 
    Status status,
    long cancelVersion, 
    Instant approvedAt, 
    Instant refundedAt
) {
    public enum Status { NO_CHARGE, PENDING, APPROVED, DECLINED, VOIDED, REFUNDED }
    public enum CancelResult { NO_CHARGE, VOIDED, REFUNDED }

    public record Details(UUID buyerId, String buyerEmail, BigDecimal amount, String code, String url,
                          Instant expiresAt, long creationVersion) {
        @Override public String toString() { return "Details[REDACTED]"; }
    }

    public static Payment placeholder(PaymentMessage message) {
        return new Payment(message.paymentId(), message.sagaId(), message.correlationId(), message.orderId(),
                null, Status.NO_CHARGE, 0, null, null);
    }

    public void checkBinding(PaymentMessage message) {
        if (!id.equals(message.paymentId()) || !sagaId.equals(message.sagaId())
                || !correlationId.equals(message.correlationId()) || !orderId.equals(message.orderId())) {
            throw new PaymentConflict("PAYMENT_BINDING_CONFLICT");
        }
    }

    public Payment create(Details input) {
        return new Payment(id, sagaId, correlationId, orderId, input, Status.PENDING, 0, null, null);
    }

    public Payment cancel(long version, Instant now) {
        return switch (status) {
            case APPROVED -> with(Status.REFUNDED, version, approvedAt, now);
            case PENDING -> with(Status.VOIDED, version, null, null);
            default -> with(status, version, approvedAt, refundedAt);
        };
    }

    public CancelResult cancelResult() {
        return switch (status) {
            case VOIDED -> CancelResult.VOIDED;
            case REFUNDED -> CancelResult.REFUNDED;
            default -> CancelResult.NO_CHARGE;
        };
    }

    public Payment apply(GatewayEvent event, Instant now) {
        if (details == null || details.amount().compareTo(event.amount()) != 0) {
            throw new PaymentConflict("PAYMENT_AMOUNT_OR_STATE_CONFLICT");
        }
        return switch (event.outcome()) {
            case APPROVED -> switch (status) {
                case APPROVED, REFUNDED -> this;
                case VOIDED -> with(Status.REFUNDED, cancelVersion, event.occurredAt(), now);
                case PENDING -> event.occurredAt().isBefore(details.expiresAt())
                        ? with(Status.APPROVED, cancelVersion, event.occurredAt(), null)
                        : with(Status.REFUNDED, cancelVersion, event.occurredAt(), now);
                default -> throw new PaymentConflict("PAYMENT_TRANSITION_CONFLICT");
            };
            case DECLINED -> switch (status) {
                case DECLINED -> this;
                case PENDING -> with(Status.DECLINED, cancelVersion, null, null);
                default -> throw new PaymentConflict("PAYMENT_TRANSITION_CONFLICT");
            };
        };
    }

    private Payment with(Status next, long version, Instant approved, Instant refunded) {
        return new Payment(id, sagaId, correlationId, orderId, details, next, version, approved, refunded);
    }

    @Override public String toString() { return "Payment[id=" + id + ", status=" + status + "]"; }
}
