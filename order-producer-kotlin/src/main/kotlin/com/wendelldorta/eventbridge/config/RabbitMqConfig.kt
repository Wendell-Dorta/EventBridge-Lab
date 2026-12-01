package com.wendelldorta.eventbridge.config

import org.springframework.amqp.core.Binding
import org.springframework.amqp.core.BindingBuilder
import org.springframework.amqp.core.DirectExchange
import org.springframework.amqp.core.Queue
import org.springframework.amqp.core.QueueBuilder
import org.springframework.amqp.core.TopicExchange
import org.springframework.amqp.support.converter.Jackson2JsonMessageConverter
import org.springframework.amqp.support.converter.MessageConverter
import org.springframework.beans.factory.annotation.Value
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration

@Configuration
class RabbitMqConfig(
    @Value("\${app.rabbitmq.exchange}") private val exchangeName: String,
    @Value("\${app.rabbitmq.queue}") private val queueName: String,
    @Value("\${app.rabbitmq.routing-key}") private val routingKey: String,
    @Value("\${app.rabbitmq.dlx}") private val dlxName: String,
    @Value("\${app.rabbitmq.dlq}") private val dlqName: String,
    @Value("\${app.rabbitmq.dlq-routing-key}") private val dlqRoutingKey: String
) {
    @Bean
    fun ordersExchange(): TopicExchange = TopicExchange(exchangeName, true, false)

    @Bean
    fun deadLetterExchange(): DirectExchange = DirectExchange(dlxName, true, false)

    @Bean
    fun ordersAuditQueue(): Queue = QueueBuilder.durable(queueName)
        .withArgument("x-dead-letter-exchange", dlxName)
        .withArgument("x-dead-letter-routing-key", dlqRoutingKey)
        .build()

    @Bean
    fun ordersAuditDlq(): Queue = QueueBuilder.durable(dlqName).build()

    @Bean
    fun ordersAuditBinding(ordersAuditQueue: Queue, ordersExchange: TopicExchange): Binding =
        BindingBuilder.bind(ordersAuditQueue).to(ordersExchange).with(routingKey)

    @Bean
    fun ordersAuditDlqBinding(ordersAuditDlq: Queue, deadLetterExchange: DirectExchange): Binding =
        BindingBuilder.bind(ordersAuditDlq).to(deadLetterExchange).with(dlqRoutingKey)

    @Bean
    fun messageConverter(): MessageConverter = Jackson2JsonMessageConverter()
}
