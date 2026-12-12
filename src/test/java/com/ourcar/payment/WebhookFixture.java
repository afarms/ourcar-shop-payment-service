package com.ourcar.payment;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.HexFormat;
import java.util.UUID;

public final class WebhookFixture {
    public static final String SECRET = "secret-for-local-payment-tests-only";
    public static final String PATH = "/api/v1/webhooks/payments";

    private WebhookFixture() {}

    public static String signature(String timestamp, String body) throws Exception {
        var mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(SECRET.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        return "sha256=" + HexFormat.of().formatHex(mac.doFinal((timestamp + "." + body).getBytes(StandardCharsets.UTF_8)));
    }

    public static String body(UUID event, UUID payment, String status, Instant at) {
        return """
                {"eventId":"%s","paymentId":"%s","status":"%s","amount":"125.00","currency":"BRL","occurredAt":"%s"}
                """.formatted(event, payment, status, at);
    }
}
