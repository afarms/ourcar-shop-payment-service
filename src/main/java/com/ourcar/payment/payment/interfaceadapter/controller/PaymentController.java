package com.ourcar.payment.payment.interfaceadapter.controller;

import com.ourcar.payment.payment.core.event.GatewayEvent;
import com.ourcar.payment.payment.core.event.PaymentMessage;
import com.ourcar.payment.payment.core.usecase.inputport.PaymentOperations;

public final class PaymentController {
    private final PaymentOperations operations;

    public PaymentController(PaymentOperations operations) { this.operations = operations; }

    public void command(PaymentMessage message) { operations.handle(message); }

    public void webhook(GatewayEvent event) { operations.accept(event); }
}
