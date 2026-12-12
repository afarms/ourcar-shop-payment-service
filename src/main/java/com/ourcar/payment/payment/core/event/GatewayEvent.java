package com.ourcar.payment.payment.core.event;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record GatewayEvent(UUID eventId, UUID paymentId, Outcome outcome, BigDecimal amount, Instant occurredAt) {
    public enum Outcome { APPROVED, DECLINED }
}
