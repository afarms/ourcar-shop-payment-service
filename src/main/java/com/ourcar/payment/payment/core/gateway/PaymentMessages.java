package com.ourcar.payment.payment.core.gateway;

import com.ourcar.payment.payment.core.event.PaymentEvent;

import java.util.UUID;

public interface PaymentMessages {
    boolean claimCommand(UUID messageId);
    boolean claimWebhook(UUID eventId, String fingerprint);
    void enqueue(PaymentEvent event);
}
