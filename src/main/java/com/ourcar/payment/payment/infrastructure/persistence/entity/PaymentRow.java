package com.ourcar.payment.payment.infrastructure.persistence.entity;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record PaymentRow(UUID id, UUID saga, UUID correlation, UUID order, UUID buyer, String email, BigDecimal amount,
                         String code, String url, String status, Long creationVersion, long cancelVersion,
                         Instant expiresAt, Instant approvedAt, Instant refundedAt) {
    @Override public String toString() { return "PaymentRow[id=" + id + ", status=" + status + "]"; }
}
