package com.ourcar.payment.payment.infrastructure.configuration;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.servers.Server;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
class OpenApiConfiguration {
    @Bean
    OpenAPI paymentApi() {
        return new OpenAPI().info(new Info().title("OurCar Payment Service").version("v1"))
                .addServersItem(new Server().url("/"));
    }
}
