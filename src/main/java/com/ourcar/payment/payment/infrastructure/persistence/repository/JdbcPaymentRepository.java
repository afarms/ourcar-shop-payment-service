package com.ourcar.payment.payment.infrastructure.persistence.repository;

import com.ourcar.payment.payment.infrastructure.persistence.entity.PaymentRow;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

@Repository
public class JdbcPaymentRepository {
    private final JdbcTemplate jdbc;

    public JdbcPaymentRepository(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    public void insertIfAbsent(UUID payment, UUID saga, UUID correlation, UUID order) {
        jdbc.update("""
                INSERT INTO payments (payment_id, saga_id, correlation_id, order_id, status)
                VALUES (?, ?, ?, ?, 'NO_CHARGE') ON CONFLICT (saga_id) DO NOTHING
                """, payment, saga, correlation, order);
    }

    public PaymentRow lockBySaga(UUID sagaId) {
        return jdbc.queryForObject("SELECT * FROM payments WHERE saga_id = ? FOR UPDATE", this::map, sagaId);
    }

    public Optional<PaymentRow> lockById(UUID id) {
        return jdbc.query("SELECT * FROM payments WHERE payment_id = ? FOR UPDATE", this::map, id).stream().findFirst();
    }

    public void update(PaymentRow row) {
        jdbc.update("""
                UPDATE payments SET buyer_id=?, buyer_email=?, amount=?, payment_code=?, payment_url=?, status=?,
                    creation_version=?, cancel_version=?, expires_at=?, approved_at=?, refunded_at=?,
                    updated_at=CURRENT_TIMESTAMP WHERE payment_id=?
                """, row.buyer(), row.email(), row.amount(), row.code(), row.url(), row.status(),
                row.creationVersion(), row.cancelVersion(), time(row.expiresAt()), time(row.approvedAt()),
                time(row.refundedAt()), row.id());
    }

    private PaymentRow map(ResultSet row, int index) throws SQLException {
        return new PaymentRow(row.getObject("payment_id", UUID.class), row.getObject("saga_id", UUID.class),
                row.getObject("correlation_id", UUID.class), row.getObject("order_id", UUID.class),
                row.getObject("buyer_id", UUID.class), row.getString("buyer_email"), row.getBigDecimal("amount"),
                row.getString("payment_code"), row.getString("payment_url"), row.getString("status"),
                row.getObject("creation_version", Long.class), row.getLong("cancel_version"),
                instant(row, "expires_at"), instant(row, "approved_at"), instant(row, "refunded_at"));
    }

    private Instant instant(ResultSet row, String column) throws SQLException {
        var value = row.getObject(column, OffsetDateTime.class);
        return value == null ? null : value.toInstant();
    }

    private OffsetDateTime time(Instant value) {
        return value == null ? null : value.atOffset(ZoneOffset.UTC);
    }
}
