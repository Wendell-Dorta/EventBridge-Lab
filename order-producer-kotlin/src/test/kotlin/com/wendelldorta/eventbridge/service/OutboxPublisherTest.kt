package com.wendelldorta.eventbridge.service

import com.fasterxml.jackson.databind.ObjectMapper
import com.wendelldorta.eventbridge.domain.OutboxEvent
import com.wendelldorta.eventbridge.domain.OutboxStatus
import com.wendelldorta.eventbridge.repository.OutboxEventRepository
import io.micrometer.core.instrument.simple.SimpleMeterRegistry
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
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
import org.springframework.data.domain.Pageable
import java.time.Instant
import java.util.Optional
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
        defaultRoutingKey = "order.created",
        maxRetries = 3
    )

    @Test
    fun `should publish pending event to RabbitMQ using eventType as routing key and mark PUBLISHED`() {
        val event = OutboxEvent(
            aggregateId = UUID.randomUUID(),
            eventType = "order.cancelled",
            payload = """{"eventId":"${UUID.randomUUID()}","traceId":"trace-abc"}"""
        )
        whenever(outboxEventRepository.claimPendingBatch(eq(OutboxStatus.PENDING), any<Instant>(), any<Pageable>()))
            .thenReturn(listOf(event))
        whenever(outboxEventRepository.save(any<OutboxEvent>())).thenAnswer { it.arguments[0] as OutboxEvent }

        publisher.publishPendingEvents()

        verify(rabbitTemplate).send(eq("eventbridge.orders.exchange"), eq("order.cancelled"), any<Message>())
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
        whenever(outboxEventRepository.claimPendingBatch(eq(OutboxStatus.PENDING), any<Instant>(), any<Pageable>()))
            .thenReturn(listOf(event))
        whenever(outboxEventRepository.save(any<OutboxEvent>())).thenAnswer { it.arguments[0] as OutboxEvent }
        doThrow(AmqpException("Broker unreachable"))
            .whenever(rabbitTemplate).send(eq("eventbridge.orders.exchange"), eq("order.created"), any<Message>())

        publisher.publishPendingEvents()

        assertEquals(3, event.retryCount)
        assertEquals(OutboxStatus.FAILED, event.status)
        assertEquals("Broker unreachable", event.lastError)
    }

    @Test
    fun `should apply exponential backoff when transient error occurs before maxRetries`() {
        val before = Instant.now()
        val event = OutboxEvent(
            aggregateId = UUID.randomUUID(),
            eventType = "order.created",
            payload = """{"eventId":"${UUID.randomUUID()}","traceId":"trace-backoff"}""",
            retryCount = 1
        )
        whenever(outboxEventRepository.claimPendingBatch(eq(OutboxStatus.PENDING), any<Instant>(), any<Pageable>()))
            .thenReturn(listOf(event))
        whenever(outboxEventRepository.save(any<OutboxEvent>())).thenAnswer { it.arguments[0] as OutboxEvent }
        doThrow(AmqpException("Temporary glitch"))
            .whenever(rabbitTemplate).send(eq("eventbridge.orders.exchange"), eq("order.created"), any<Message>())

        publisher.publishPendingEvents()

        assertEquals(2, event.retryCount)
        assertEquals(OutboxStatus.PENDING, event.status)
        assertTrue(event.nextAttemptAt.isAfter(before.plusSeconds(3)))
    }

    @Test
    fun `should reset failed outbox event back to PENDING on retry`() {
        val event = OutboxEvent(
            aggregateId = UUID.randomUUID(),
            eventType = "order.created",
            payload = "{}",
            status = OutboxStatus.FAILED,
            retryCount = 5,
            lastError = "Timeout"
        )
        whenever(outboxEventRepository.findById(event.id)).thenReturn(Optional.of(event))
        whenever(outboxEventRepository.save(any<OutboxEvent>())).thenAnswer { it.arguments[0] as OutboxEvent }

        val res = publisher.retryEvent(event.id)

        assertEquals(OutboxStatus.PENDING, res.status)
        assertEquals(0, res.retryCount)
        assertNull(res.lastError)
    }

    @Test
    fun `should aggregate outbox stats in a single grouped query`() {
        whenever(outboxEventRepository.countGroupedByStatus()).thenReturn(
            listOf(
                arrayOf<Any>(OutboxStatus.PUBLISHED, 7L),
                arrayOf<Any>(OutboxStatus.PENDING, 2L)
            )
        )

        val stats = publisher.getStats()

        assertEquals(2L, stats.pending)
        assertEquals(7L, stats.published)
        assertEquals(0L, stats.failed)
    }
}
