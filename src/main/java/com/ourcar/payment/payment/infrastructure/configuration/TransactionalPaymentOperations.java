package com.ourcar.payment.payment.infrastructure.configuration;

import com.ourcar.payment.payment.core.event.GatewayEvent;
import com.ourcar.payment.payment.core.event.PaymentMessage;
import com.ourcar.payment.payment.core.gateway.PaymentGateway;
import com.ourcar.payment.payment.core.gateway.PaymentMessages;
import com.ourcar.payment.payment.core.usecase.ProcessPayment;
import com.ourcar.payment.payment.core.usecase.inputport.PaymentOperations;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.net.URI;
import java.time.Clock;

@Service
public class TransactionalPaymentOperations implements PaymentOperations {
    private final ProcessPayment payments;

    public TransactionalPaymentOperations(PaymentGateway gateway, PaymentMessages messages, Clock clock,
                                          @Value("${payment.mock.base-url}") URI baseUrl) {
        if (!"https".equals(baseUrl.getScheme()) || baseUrl.getHost() == null || baseUrl.getUserInfo() != null
                || baseUrl.getQuery() != null || baseUrl.getFragment() != null || !baseUrl.getPath().endsWith("/")) {
            throw new IllegalArgumentException("Mock payment base URL must be HTTPS and end with a slash.");
        }
        this.payments = new ProcessPayment(gateway, messages, clock, baseUrl);
    }

    @Override
    @Transactional
    public void handle(PaymentMessage command) { payments.handle(command); }

    @Override
    @Transactional
    public void accept(GatewayEvent event) { payments.accept(event); }
}
