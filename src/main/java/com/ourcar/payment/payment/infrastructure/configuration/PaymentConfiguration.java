package com.ourcar.payment.payment.infrastructure.configuration;

import com.ourcar.payment.payment.core.usecase.inputport.PaymentOperations;
import com.ourcar.payment.payment.interfaceadapter.controller.PaymentController;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;

@Configuration
class PaymentConfiguration {
    @Bean
    Clock paymentClock() { return Clock.systemUTC(); }

    @Bean
    PaymentController paymentController(PaymentOperations operations) { return new PaymentController(operations); }
}
