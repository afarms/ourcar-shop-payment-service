package com.ourcar.payment.payment.infrastructure.persistence.repository;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.UUID;

@Repository
public class JdbcPaymentMessageRepository {
    private final JdbcTemplate jdbc;

    public JdbcPaymentMessageRepository(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    public boolean claimCommand(UUID id) {
        return jdbc.update("INSERT INTO payment_inbox (message_id) VALUES (?) ON CONFLICT DO NOTHING", id) == 1;
    }

    public boolean claimWebhook(UUID id, String fingerprint) {
        return jdbc.update("""
                INSERT INTO payment_webhook_events (event_id, fingerprint) VALUES (?, ?) ON CONFLICT DO NOTHING
                """, id, fingerprint) == 1;
    }

    public String fingerprint(UUID id) {
        return jdbc.queryForObject("SELECT fingerprint FROM payment_webhook_events WHERE event_id = ?", String.class, id);
    }

    public void enqueue(UUID id, String destination, String body) {
        jdbc.update("INSERT INTO payment_outbox (message_id, destination, body) VALUES (?,?,?)", id, destination, body);
    }

    public Optional<Pending> lockNext() {
        return jdbc.query("""
                SELECT message_id, destination, body FROM payment_outbox WHERE published_at IS NULL
                ORDER BY created_at, message_id LIMIT 1 FOR UPDATE SKIP LOCKED
                """, (row, number) -> new Pending(row.getObject("message_id", UUID.class),
                row.getString("destination"), row.getString("body"))).stream().findFirst();
    }

    public void markPublished(UUID id) {
        jdbc.update("UPDATE payment_outbox SET published_at=CURRENT_TIMESTAMP WHERE message_id=?", id);
    }

    public record Pending(UUID id, String destination, String body) {
        @Override public String toString() { return "Pending[id=" + id + "]"; }
    }
}
