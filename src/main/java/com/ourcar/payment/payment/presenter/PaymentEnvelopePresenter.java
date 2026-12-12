package com.ourcar.payment.payment.presenter;

import com.ourcar.payment.payment.core.event.PaymentEvent;

import java.util.Map;
import java.util.UUID;

public final class PaymentEnvelopePresenter {
    public Envelope present(PaymentEvent event) {
        return new Envelope(1, event.messageId(), event.sagaId(), event.correlationId(), event.type(),
                "ourcar-shop-payment-service", event.timestamp().toString(), event.version(), event.payload());
    }

    public record Envelope(int schemaVersion, UUID messageId, UUID sagaId, UUID correlationId, String commandType,
                           String source, String timestamp, long sagaVersion, Map<String, Object> payload) {
        @Override public String toString() { return "Envelope[id=" + messageId + ", type=" + commandType + "]"; }
    }
}
