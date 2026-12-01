package com.wendelldorta.eventbridge.config

import io.swagger.v3.oas.models.OpenAPI
import io.swagger.v3.oas.models.info.Contact
import io.swagger.v3.oas.models.info.Info
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration

@Configuration
class OpenApiConfig {
    @Bean
    fun eventBridgeOpenApi(): OpenAPI = OpenAPI().info(
        Info()
            .title("EventBridge Lab - Order Producer API")
            .version("1.0.0")
            .description("API REST em Kotlin + Spring Boot 3 com Transactional Outbox, Idempotência e publicação assíncrona no RabbitMQ.")
            .contact(
                Contact()
                    .name("Wendell Dorta")
                    .email("wendelldorta.comercial@gmail.com")
                    .url("https://github.com/Wendell-Dorta/EventBridge-Lab")
            )
    )
}
