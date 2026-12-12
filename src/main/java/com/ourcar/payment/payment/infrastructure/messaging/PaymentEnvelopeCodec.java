package com.ourcar.payment.payment.infrastructure.messaging;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ourcar.payment.payment.core.event.GatewayEvent;
import com.ourcar.payment.payment.core.event.PaymentEvent;
import com.ourcar.payment.payment.core.event.PaymentMessage;
import com.ourcar.payment.payment.presenter.PaymentEnvelopePresenter;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.UUID;
import java.util.regex.Pattern;

@Component
public class PaymentEnvelopeCodec {
    private static final Pattern AMOUNT = Pattern.compile("[0-9]{1,17}\\.[0-9]{2}");
    private static final Pattern UTC = Pattern.compile(
            "[0-9]{4}-[0-9]{2}-[0-9]{2}T[0-9]{2}:[0-9]{2}:[0-9]{2}(?:\\.[0-9]{1,9})?(?:Z|\\+00:00)");
    private final ObjectMapper json;
    private final PaymentEnvelopePresenter presenter = new PaymentEnvelopePresenter();

    public PaymentEnvelopeCodec(ObjectMapper json) { this.json = json; }

    public PaymentMessage readCommand(String body) {
        try {
            var root = object(json.reader().with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS,
                    DeserializationFeature.FAIL_ON_READING_DUP_TREE_KEY).readTree(body));
            if (positive(root, "schemaVersion") != 1 || !"ourcar-shop-orchestrator".equals(string(root, "source"))) {
                throw invalid();
            }
            timestamp(root, "timestamp");
            var payload = object(root.path("payload"));
            PaymentMessage.Payload input = switch (string(root, "commandType")) {
                case "CreatePayment" -> new PaymentMessage.Create(uuid(payload, "buyerId"), email(payload),
                        amount(payload), timestamp(payload, "expiresAt"));
                case "CancelPayment" -> new PaymentMessage.Cancel(PaymentMessage.Reason.valueOf(string(payload, "reason")));
                default -> throw invalid();
            };
            return new PaymentMessage(uuid(root, "messageId"), uuid(root, "sagaId"), uuid(root, "correlationId"),
                    uuid(payload, "orderId"), uuid(payload, "paymentId"), positive(root, "sagaVersion"), input);
        } catch (JsonProcessingException | java.time.DateTimeException | IllegalArgumentException exception) {
            throw invalid();
        }
    }

    public GatewayEvent readWebhook(byte[] body) {
        try {
            var root = object(json.readerFor(JsonNode.class).with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS,
                    DeserializationFeature.FAIL_ON_READING_DUP_TREE_KEY).readValue(body));
            if (root.size() != 6) {
                throw invalid();
            }
            return new GatewayEvent(uuid(root, "eventId"), uuid(root, "paymentId"),
                    GatewayEvent.Outcome.valueOf(string(root, "status")), amount(root), timestamp(root, "occurredAt"));
        } catch (IOException | java.time.DateTimeException | IllegalArgumentException exception) {
            throw invalid();
        }
    }

    public String write(PaymentEvent event) {
        try {
            return json.writeValueAsString(presenter.present(event));
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Cannot encode payment event.");
        }
    }

    private JsonNode object(JsonNode value) {
        if (value == null || !value.isObject()) { throw invalid(); }
        return value;
    }

    private String email(JsonNode node) {
        var value = string(node, "buyerEmail");
        if (value.length() > 2048 || !value.matches("[^\\s@]+@[^\\s@]+")) { throw invalid(); }
        return value;
    }

    private BigDecimal amount(JsonNode node) {
        var text = string(node, "amount");
        if (!"BRL".equals(string(node, "currency")) || !AMOUNT.matcher(text).matches()) { throw invalid(); }
        var value = new BigDecimal(text);
        if (value.signum() <= 0) { throw invalid(); }
        return value;
    }

    private Instant timestamp(JsonNode node, String field) {
        var value = string(node, field);
        if (!UTC.matcher(value).matches()) { throw invalid(); }
        return OffsetDateTime.parse(value).toInstant();
    }

    private UUID uuid(JsonNode node, String field) {
        var text = string(node, field);
        var id = UUID.fromString(text);
        if (!id.toString().equalsIgnoreCase(text)) { throw invalid(); }
        return id;
    }

    private long positive(JsonNode node, String field) {
        var value = node.path(field);
        if (!value.isIntegralNumber() || !value.canConvertToLong() || value.longValue() < 1) { throw invalid(); }
        return value.longValue();
    }

    private String string(JsonNode node, String field) {
        var value = node.path(field);
        if (!value.isTextual() || value.textValue().isBlank()) { throw invalid(); }
        return value.textValue();
    }

    private IllegalArgumentException invalid() { return new IllegalArgumentException("Invalid payment message."); }
}
