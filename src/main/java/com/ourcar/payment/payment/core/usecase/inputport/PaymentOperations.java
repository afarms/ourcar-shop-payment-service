package com.ourcar.payment.payment.core.usecase.inputport;

import com.ourcar.payment.payment.core.event.GatewayEvent;
import com.ourcar.payment.payment.core.event.PaymentMessage;

public interface PaymentOperations {
    void handle(PaymentMessage command);
    void accept(GatewayEvent event);
}
