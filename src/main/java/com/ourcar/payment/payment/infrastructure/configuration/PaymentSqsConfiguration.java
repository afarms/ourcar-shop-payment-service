package com.ourcar.payment.payment.infrastructure.configuration;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.scheduling.annotation.EnableScheduling;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.sqs.SqsClient;

import java.time.Duration;

@Configuration
@Profile("prod")
@EnableScheduling
class PaymentSqsConfiguration {
    @Bean
    SqsClient paymentSqsClient(@Value("${payment.aws.region}") String region) {
        return SqsClient.builder().region(Region.of(region))
                .overrideConfiguration(config -> config.apiCallTimeout(Duration.ofSeconds(28))
                        .apiCallAttemptTimeout(Duration.ofSeconds(16)))
                .build();
    }
}
