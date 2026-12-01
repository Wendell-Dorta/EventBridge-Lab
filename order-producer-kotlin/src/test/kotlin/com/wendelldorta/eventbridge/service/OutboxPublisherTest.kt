package com.wendelldorta.eventbridge.service

import com.fasterxml.jackson.databind.ObjectMapper
import com.wendelldorta.eventbridge.domain.OutboxEvent
import com.wendelldorta.eventbridge.domain.OutboxStatus
import com.wendelldorta.eventbridge.repository.OutboxEventRepository
import io.micrometer.core.instrument.simple.SimpleMeterRegistry
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import org.mockito.kotlin.any
import org.mockito.kotlin.doThrow
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever
import org.springframework.amqp.AmqpException
import org.springframework.amqp.core.Message
import org.springframework.amqp.rabbit.core.RabbitTemplate
import java.util.UUID

class OutboxPublisherTest {

    private val outboxEventRepository: OutboxEventRepository = mock()
    private val rabbitTemplate: RabbitTemplate = mock()
    private val objectMapper = ObjectMapper()
    private val meterRegistry = SimpleMeterRegistry()

    private val publisher = OutboxPublisher(
        outboxEventRepository = outboxEventRepository,
        rabbitTemplate = rabbitTemplate,
        objectMapper = objectMapper,
        meterRegistry = meterRegistry,
        exchangeName = "eventbridge.orders.exchange",
        routingKey = "order.created",
        maxRetries = 3
    )

    @Test
    fun `should publish pending event to RabbitMQ and mark status as PUBLISHED`() {
        val event = OutboxEvent(
            aggregateId = UUID.randomUUID(),
            eventType = "order.created",
            payload = """{"eventId":"${UUID.randomUUID()}","traceId":"trace-abc"}"""
        )
        whenever(outboxEventRepository.findTop50ByStatusOrderByCreatedAtAsc(OutboxStatus.PENDING))
            .thenReturn(listOf(event))
        whenever(outboxEventRepository.save(any<OutboxEvent>())).thenAnswer { it.arguments[0] as OutboxEvent }

        publisher.publishPendingEvents()

        verify(rabbitTemplate).send(eq("eventbridge.orders.exchange"), eq("order.created"), any<Message>())
        assertEquals(OutboxStatus.PUBLISHED, event.status)
        assertNotNull(event.publishedAt)
        assertNull(event.lastError)
    }

    @Test
    fun `should increment retry count and mark FAILED when broker errors reach maxRetries`() {
        val event = OutboxEvent(
            aggregateId = UUID.randomUUID(),
            eventType = "order.created",
            payload = """{"eventId":"${UUID.randomUUID()}","traceId":"trace-err"}""",
            retryCount = 2
        )
        whenever(outboxEventRepository.findTop50ByStatusOrderByCreatedAtAsc(OutboxStatus.PENDING))
            .thenReturn(listOf(event))
        whenever(outboxEventRepository.save(any<OutboxEvent>())).thenAnswer { it.arguments[0] as OutboxEvent }
        doThrow(AmqpException("Broker unreachable"))
            .whenever(rabbitTemplate).send(eq("eventbridge.orders.exchange"), eq("order.created"), any<Message>())

        publisher.publishPendingEvents()

        assertEquals(3, event.retryCount)
        assertEquals(OutboxStatus.FAILED, event.status)
        assertEquals("Broker unreachable", event.lastError)
    }
}
