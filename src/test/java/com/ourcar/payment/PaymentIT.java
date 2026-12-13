package com.ourcar.payment;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ourcar.payment.payment.infrastructure.messaging.PaymentEnvelopeCodec;
import com.ourcar.payment.payment.interfaceadapter.controller.PaymentController;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static com.ourcar.payment.WebhookFixture.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = "payment.webhook.secret=" + SECRET)
@AutoConfigureMockMvc
@ActiveProfiles("local")
@Testcontainers
class PaymentIT {
    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:17-alpine")
            .withDatabaseName("ourcar_shop_payment_db");

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
    }

    @Autowired PaymentController payments;
    @Autowired PaymentEnvelopeCodec codec;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;
    @Autowired MockMvc mvc;

    @BeforeEach
    void clean() {
        //arrange
        jdbc.update("TRUNCATE payments, payment_inbox, payment_outbox, payment_webhook_events");
    }

    @Test
    void exposesHealthProbesWithTheDatabaseReady() throws Exception {
        //arrange
        var liveness = get("/actuator/health/liveness");
        var readiness = get("/actuator/health/readiness");

        //act
        var live = mvc.perform(liveness);
        var ready = mvc.perform(readiness);

        //assert
        live.andExpect(status().isOk()).andExpect(jsonPath("$.status").value("UP"));
        ready.andExpect(status().isOk()).andExpect(jsonPath("$.status").value("UP"));
    }

    @Test
    void publishesSwaggerUiAndDocumentsTheSignedWebhook() throws Exception {
        //arrange
        var docsRequest = get("/v3/api-docs");
        var uiRequest = get("/swagger-ui.html");

        //act
        var docs = mvc.perform(docsRequest);
        var ui = mvc.perform(uiRequest);

        //assert
        docs.andExpect(status().isOk())
                .andExpect(jsonPath("$.servers[0].url").value("/"))
                .andExpect(jsonPath("$.paths['/api/v1/webhooks/payments'].post").exists())
                .andExpect(jsonPath("$.paths['/api/v1/webhooks/payments'].post.parameters[*].name",
                        org.hamcrest.Matchers.containsInAnyOrder("X-Webhook-Timestamp", "X-Webhook-Signature")));
        ui.andExpect(status().isFound()).andExpect(redirectedUrl("/swagger-ui/index.html"));
    }

    @Test
    void createsOnePaymentAndNotificationAcrossBothKindsOfReplay() throws Exception {
        //arrange
        var ids = new Ids();
        var message = UUID.randomUUID();

        //act
        command(ids, message, "CreatePayment", 1);
        command(ids, message, "CreatePayment", 1);
        command(ids, UUID.randomUUID(), "CreatePayment", 1);
        var email = events("SendEmail").getFirst();

        //assert
        assertThat(state(ids)).isEqualTo("PENDING");
        assertThat(events("SendEmail")).hasSize(1);
        assertThat(count("payment_inbox")).isEqualTo(2);
        assertThat(email.at("/payload/buyerEmail").asText()).isEqualTo("buyer@example.com");
        assertThat(email.at("/payload/template").asText()).isEqualTo("PAYMENT_CODE");
        assertThat(email.at("/payload/templateData/paymentCode").asText()).startsWith("MOCK-");
        assertThat(email.at("/payload/templateData/paymentUrl").asText()).startsWith("https://");
        assertThat(email.at("/payload/templateData/paymentId").asText()).isEqualTo(ids.payment().toString());
    }

    @Test
    void approvesAndDeclinesWithStableEventsForRepeatedResults() throws Exception {
        //arrange
        var approved = initialized();
        var declined = initialized();
        var at = Instant.now().minusSeconds(1);
        var approval = body(UUID.randomUUID(), approved.payment(), "APPROVED", at);
        var refusal = body(UUID.randomUUID(), declined.payment(), "DECLINED", at);

        //act
        send(approval).andExpect(status().isNoContent());
        send(approval).andExpect(status().isNoContent());
        send(body(UUID.randomUUID(), approved.payment(), "APPROVED", at)).andExpect(status().isNoContent());
        send(refusal).andExpect(status().isNoContent());
        send(refusal).andExpect(status().isNoContent());
        var incompatible = send(body(UUID.randomUUID(), approved.payment(), "DECLINED", at));

        //assert
        incompatible.andExpect(status().isConflict());
        assertThat(state(approved)).isEqualTo("APPROVED");
        assertThat(state(declined)).isEqualTo("DECLINED");
        assertThat(events("PaymentApproved")).hasSize(1);
        assertThat(events("PaymentFailed")).hasSize(1);
        assertThat(events("PaymentApproved").getFirst().at("/payload/amount").asText()).isEqualTo("125.00");
        assertThat(events("PaymentFailed").getFirst().at("/payload/reason").asText()).isEqualTo("PAYMENT_DECLINED");
        assertThat(events("PaymentApproved").getFirst().path("sagaVersion").asLong()).isEqualTo(1);
    }

    @Test
    void validatesSignatureFreshnessAndEventIdentity() throws Exception {
        //arrange
        var ids = initialized();
        var at = Instant.now().minusSeconds(1);
        var event = UUID.randomUUID();
        var raw = body(event, ids.payment(), "DECLINED", at);
        var now = Long.toString(Instant.now().getEpochSecond());
        var expired = Long.toString(Instant.now().minusSeconds(600).getEpochSecond());

        //act
        var tampered = send(raw.replace("125.00", "120.00"), now, signature(now, raw));
        var stale = send(raw, expired, signature(expired, raw));
        var invalid = send("{}");
        var accepted = send(raw);
        var conflicting = send(body(event, ids.payment(), "APPROVED", at));

        //assert
        tampered.andExpect(status().isUnauthorized());
        stale.andExpect(status().isUnauthorized());
        invalid.andExpect(status().isBadRequest());
        accepted.andExpect(status().isNoContent());
        conflicting.andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("WEBHOOK_EVENT_ID_CONFLICT"));
        assertThat(count("payment_webhook_events")).isEqualTo(1);
    }

    @Test
    void acknowledgesVoidRefundAndNoChargeAndBlocksLateCreation() throws Exception {
        //arrange
        var open = initialized();
        var paid = initialized();
        var missing = new Ids();
        send(body(UUID.randomUUID(), paid.payment(), "APPROVED", Instant.now().minusSeconds(1)));
        var openCancel = UUID.randomUUID();
        var paidCancel = UUID.randomUUID();
        var missingCancel = UUID.randomUUID();

        //act
        command(open, openCancel, "CancelPayment", 3);
        command(open, openCancel, "CancelPayment", 3);
        command(paid, paidCancel, "CancelPayment", 3);
        command(missing, missingCancel, "CancelPayment", 3);
        command(missing, UUID.randomUUID(), "CreatePayment", 1);

        //assert
        var acks = events("SagaActionApplied");
        assertThat(acks).extracting(event -> event.at("/payload/result").asText())
                .containsExactlyInAnyOrder("VOIDED", "REFUNDED", "NO_CHARGE");
        assertThat(acks).extracting(event -> event.at("/payload/appliedMessageId").asText())
                .containsExactlyInAnyOrder(openCancel.toString(), paidCancel.toString(), missingCancel.toString());
        assertThat(acks).allMatch(event -> event.path("sagaVersion").asLong() == 3
                && "CancelPayment".equals(event.at("/payload/action").asText()));
        assertThat(state(open)).isEqualTo("VOIDED");
        assertThat(state(paid)).isEqualTo("REFUNDED");
        assertThat(state(missing)).isEqualTo("NO_CHARGE");
        assertThat(events("SendEmail")).hasSize(2);
    }

    @Test
    void webhookAndCancelCompeteWithoutLeavingAnApprovedCharge() throws Exception {
        //arrange
        var ids = initialized();
        var approval = body(UUID.randomUUID(), ids.payment(), "APPROVED", Instant.now().minusSeconds(1));
        var barrier = new CyclicBarrier(2);

        //act
        try (var executor = Executors.newFixedThreadPool(2)) {
            var webhook = executor.submit(() -> { barrier.await(5, TimeUnit.SECONDS); return send(approval); });
            var cancel = executor.submit(() -> {
                barrier.await(5, TimeUnit.SECONDS);
                command(ids, UUID.randomUUID(), "CancelPayment", 3);
                return true;
            });
            webhook.get(10, TimeUnit.SECONDS).andExpect(status().isNoContent());
            cancel.get(10, TimeUnit.SECONDS);
        }
        command(ids, UUID.randomUUID(), "CancelPayment", 4);

        //assert
        assertThat(state(ids)).isEqualTo("REFUNDED");
        assertThat(events("PaymentApproved")).hasSize(1);
        assertThat(events("SagaActionApplied")).anyMatch(event -> event.path("sagaVersion").asLong() == 4
                && "REFUNDED".equals(event.at("/payload/result").asText()));
    }

    private Ids initialized() {
        var ids = new Ids();
        command(ids, UUID.randomUUID(), "CreatePayment", 1);
        return ids;
    }

    private void command(Ids ids, UUID message, String type, long revision) {
        var envelope = json.createObjectNode().put("schemaVersion", 1).put("messageId", message.toString())
                .put("sagaId", ids.saga().toString()).put("correlationId", ids.correlation().toString())
                .put("commandType", type).put("source", "ourcar-shop-orchestrator")
                .put("timestamp", Instant.now().toString()).put("sagaVersion", revision);
        var payload = envelope.putObject("payload").put("orderId", ids.order().toString())
                .put("paymentId", ids.payment().toString());
        if (type.equals("CreatePayment")) {
            payload.put("amount", "125.00").put("currency", "BRL").put("buyerId", ids.buyer().toString())
                    .put("buyerEmail", "buyer@example.com").put("expiresAt", Instant.now().plusSeconds(600).toString());
        } else {
            payload.put("reason", "CUSTOMER_CANCELED");
        }
        payments.command(codec.readCommand(envelope.toString()));
    }

    private ResultActions send(String raw) throws Exception {
        var at = Long.toString(Instant.now().getEpochSecond());
        return send(raw, at, signature(at, raw));
    }

    private ResultActions send(String raw, String at, String signature) throws Exception {
        return mvc.perform(post(PATH).contentType(APPLICATION_JSON).header("X-Webhook-Timestamp", at)
                .header("X-Webhook-Signature", signature).content(raw));
    }

    private String state(Ids ids) {
        return jdbc.queryForObject("SELECT status FROM payments WHERE payment_id=?", String.class, ids.payment());
    }

    private long count(String table) {
        return jdbc.queryForObject("SELECT count(*) FROM " + table, Long.class);
    }

    private List<JsonNode> events(String type) throws Exception {
        var result = new java.util.ArrayList<JsonNode>();
        for (String body : jdbc.queryForList(
                "SELECT body FROM payment_outbox WHERE body::jsonb ->> 'commandType'=?", String.class, type)) {
            result.add(json.readTree(body));
        }
        return result;
    }

    private record Ids(UUID payment, UUID saga, UUID correlation, UUID order, UUID buyer) {
        Ids() { this(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID()); }
    }
}
