package com.ourcar.payment.payment.core.event;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

public record PaymentEvent(UUID messageId, UUID sagaId, UUID correlationId, long version, Instant timestamp,
                           String type, Destination destination, Map<String, Object> payload) {
    public PaymentEvent { payload = Map.copyOf(payload); }

    public enum Destination { ORCHESTRATOR, NOTIFICATION }

    @Override public String toString() { return "PaymentEvent[id=" + messageId + ", type=" + type + "]"; }
}
