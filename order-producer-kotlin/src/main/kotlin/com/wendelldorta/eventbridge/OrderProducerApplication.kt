package com.wendelldorta.eventbridge

import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.boot.autoconfigure.security.servlet.UserDetailsServiceAutoConfiguration
import org.springframework.boot.runApplication
import org.springframework.context.annotation.Configuration
import org.springframework.scheduling.annotation.EnableScheduling

@SpringBootApplication(exclude = [UserDetailsServiceAutoConfiguration::class])
class OrderProducerApplication

@Configuration
@EnableScheduling
@ConditionalOnProperty(
    name = ["app.outbox.scheduling-enabled"],
    havingValue = "true",
    matchIfMissing = true
)
class SchedulingConfig

fun main(args: Array<String>) {
    runApplication<OrderProducerApplication>(*args)
}
