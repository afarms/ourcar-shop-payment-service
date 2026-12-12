package com.ourcar.payment.payment.infrastructure.persistence.adapter;

import com.ourcar.payment.payment.core.event.PaymentEvent;
import com.ourcar.payment.payment.core.exception.PaymentConflict;
import com.ourcar.payment.payment.core.gateway.PaymentMessages;
import com.ourcar.payment.payment.infrastructure.messaging.PaymentEnvelopeCodec;
import com.ourcar.payment.payment.infrastructure.persistence.repository.JdbcPaymentMessageRepository;
import org.springframework.stereotype.Component;

import java.util.UUID;

@Component
public class PaymentMessageStore implements PaymentMessages {
    private final JdbcPaymentMessageRepository repository;
    private final PaymentEnvelopeCodec codec;

    public PaymentMessageStore(JdbcPaymentMessageRepository repository, PaymentEnvelopeCodec codec) {
        this.repository = repository;
        this.codec = codec;
    }

    @Override
    public boolean claimCommand(UUID id) { return repository.claimCommand(id); }

    @Override
    public boolean claimWebhook(UUID id, String fingerprint) {
        if (repository.claimWebhook(id, fingerprint)) {
            return true;
        }
        if (!fingerprint.equals(repository.fingerprint(id))) {
            throw new PaymentConflict("WEBHOOK_EVENT_ID_CONFLICT");
        }
        return false;
    }

    @Override
    public void enqueue(PaymentEvent event) {
        repository.enqueue(event.messageId(), event.destination().name(), codec.write(event));
    }
}
