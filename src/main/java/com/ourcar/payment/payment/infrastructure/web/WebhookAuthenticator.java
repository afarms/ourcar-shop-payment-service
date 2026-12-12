package com.ourcar.payment.payment.infrastructure.web;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.stereotype.Component;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;

@Component
class WebhookAuthenticator {
    private final byte[] secret;
    private final Clock clock;
    private final Duration tolerance;

    WebhookAuthenticator(@Value("${payment.webhook.secret}") String secret,
                         @Value("${payment.webhook.tolerance}") Duration tolerance, Clock clock, Environment environment) {
        this.secret = secret.getBytes(StandardCharsets.UTF_8);
        if ((environment.acceptsProfiles(Profiles.of("prod")) || !secret.isEmpty()) && this.secret.length < 32) {
            throw new IllegalArgumentException("Webhook secret must contain at least 32 UTF-8 bytes.");
        }
        if (tolerance.isZero() || tolerance.isNegative()) {
            throw new IllegalArgumentException("Webhook tolerance must be positive.");
        }
        this.clock = clock;
        this.tolerance = tolerance;
    }

    boolean valid(String timestamp, String signature, byte[] body) {
        if (secret.length == 0 || timestamp == null || !timestamp.matches("[0-9]{1,12}")
                || signature == null || !signature.matches("sha256=[0-9a-fA-F]{64}")) {
            return false;
        }
        var now = clock.instant();
        var signedAt = Instant.ofEpochSecond(Long.parseLong(timestamp));
        if (signedAt.isBefore(now.minus(tolerance)) || signedAt.isAfter(now.plus(tolerance))) {
            return false;
        }
        try {
            var mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret, "HmacSHA256"));
            mac.update((timestamp + ".").getBytes(StandardCharsets.US_ASCII));
            return MessageDigest.isEqual(mac.doFinal(body), HexFormat.of().parseHex(signature.substring(7)));
        } catch (GeneralSecurityException exception) {
            throw new IllegalStateException("Cannot verify webhook.");
        }
    }
}
