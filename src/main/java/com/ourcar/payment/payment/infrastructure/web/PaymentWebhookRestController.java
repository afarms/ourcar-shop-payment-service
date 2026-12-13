package com.ourcar.payment.payment.infrastructure.web;

import com.ourcar.payment.payment.infrastructure.messaging.PaymentEnvelopeCodec;
import com.ourcar.payment.payment.interfaceadapter.controller.PaymentController;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.ExampleObject;
import io.swagger.v3.oas.annotations.media.Schema;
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
    @Operation(summary = "Receber resultado do pagamento",
            description = "Envie o timestamp e a assinatura HMAC calculada sobre o corpo JSON exato.",
            requestBody = @io.swagger.v3.oas.annotations.parameters.RequestBody(required = true,
                    content = @Content(mediaType = "application/json", schema = @Schema(type = "object"),
                            examples = @ExampleObject(value = """
                                    {
                                      "eventId": "3c026217-e409-4e86-a6fb-da8ce574abfc",
                                      "paymentId": "b9bcfeee-007d-4f78-af1e-32b0e9dfa41e",
                                      "status": "APPROVED",
                                      "amount": "125.00",
                                      "currency": "BRL",
                                      "occurredAt": "2026-12-13T12:00:00Z"
                                    }
                                    """))))
    void receive(@Parameter(required = true) @RequestHeader(value = "X-Webhook-Timestamp", required = false) String timestamp,
                 @Parameter(required = true) @RequestHeader(value = "X-Webhook-Signature", required = false) String signature,
                 @RequestBody byte[] body) {
        if (!authenticator.valid(timestamp, signature, body)) {
            throw new InvalidWebhookSignature();
        }
        payments.webhook(codec.readWebhook(body));
    }

    static final class InvalidWebhookSignature extends RuntimeException {}
}
