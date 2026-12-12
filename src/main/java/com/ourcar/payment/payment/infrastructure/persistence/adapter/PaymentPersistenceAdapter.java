package com.ourcar.payment.payment.infrastructure.persistence.adapter;

import com.ourcar.payment.payment.core.entity.Payment;
import com.ourcar.payment.payment.core.gateway.PaymentGateway;
import com.ourcar.payment.payment.infrastructure.persistence.entity.PaymentRow;
import com.ourcar.payment.payment.infrastructure.persistence.repository.JdbcPaymentRepository;
import org.springframework.stereotype.Component;

import java.util.Optional;
import java.util.UUID;

@Component
public class PaymentPersistenceAdapter implements PaymentGateway {
    private final JdbcPaymentRepository repository;

    public PaymentPersistenceAdapter(JdbcPaymentRepository repository) { this.repository = repository; }

    @Override
    public Payment lockOrInsert(Payment payment) {
        repository.insertIfAbsent(payment.id(), payment.sagaId(), payment.correlationId(), payment.orderId());
        return toDomain(repository.lockBySaga(payment.sagaId()));
    }

    @Override
    public Optional<Payment> lockById(UUID paymentId) {
        return repository.lockById(paymentId).map(this::toDomain);
    }

    @Override
    public void update(Payment payment) {
        var details = payment.details();
        repository.update(new PaymentRow(payment.id(), payment.sagaId(), payment.correlationId(), payment.orderId(),
                details == null ? null : details.buyerId(), details == null ? null : details.buyerEmail(),
                details == null ? null : details.amount(), details == null ? null : details.code(),
                details == null ? null : details.url(), payment.status().name(),
                details == null ? null : details.creationVersion(), payment.cancelVersion(),
                details == null ? null : details.expiresAt(), payment.approvedAt(), payment.refundedAt()));
    }

    private Payment toDomain(PaymentRow row) {
        var details = row.creationVersion() == null ? null : new Payment.Details(row.buyer(), row.email(),
                row.amount(), row.code(), row.url(), row.expiresAt(), row.creationVersion());
        return new Payment(row.id(), row.saga(), row.correlation(), row.order(), details,
                Payment.Status.valueOf(row.status()), row.cancelVersion(), row.approvedAt(), row.refundedAt());
    }
}
