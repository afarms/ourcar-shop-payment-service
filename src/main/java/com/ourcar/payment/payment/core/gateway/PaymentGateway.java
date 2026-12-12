package com.ourcar.payment.payment.core.gateway;

import com.ourcar.payment.payment.core.entity.Payment;

import java.util.Optional;
import java.util.UUID;

public interface PaymentGateway {
    Payment lockOrInsert(Payment placeholder);
    Optional<Payment> lockById(UUID paymentId);
    void update(Payment payment);
}
