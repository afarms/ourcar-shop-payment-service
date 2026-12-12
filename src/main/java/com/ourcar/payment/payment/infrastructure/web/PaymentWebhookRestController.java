package com.ourcar.payment.payment.infrastructure.web;

import com.ourcar.payment.payment.infrastructure.messaging.PaymentEnvelopeCodec;
import com.ourcar.payment.payment.interfaceadapter.controller.PaymentController;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

@RestController
class PaymentWebhookRestController {
    private final PaymentController payments;
    private final PaymentEnvelopeCodec codec;
    private final WebhookAuthenticator authenticator;

    PaymentWebhookRestController(PaymentController payments, PaymentEnvelopeCodec codec, WebhookAuthenticator authenticator) {
        this.payments = payments;
        this.codec = codec;
        this.authenticator = authenticator;
    }

    @PostMapping(path = "/api/v1/webhooks/payments", consumes = "application/json")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void receive(@RequestHeader(value = "X-Webhook-Timestamp", required = false) String timestamp,
                 @RequestHeader(value = "X-Webhook-Signature", required = false) String signature,
                 @RequestBody byte[] body) {
        if (!authenticator.valid(timestamp, signature, body)) {
            throw new InvalidWebhookSignature();
        }
        payments.webhook(codec.readWebhook(body));
    }

    static final class InvalidWebhookSignature extends RuntimeException {}
}
