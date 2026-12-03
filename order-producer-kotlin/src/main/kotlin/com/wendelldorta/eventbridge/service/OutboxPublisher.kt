package com.wendelldorta.eventbridge.service

import com.fasterxml.jackson.databind.ObjectMapper
import com.wendelldorta.eventbridge.domain.OutboxEvent
import com.wendelldorta.eventbridge.domain.OutboxStatus
import com.wendelldorta.eventbridge.dto.OutboxEventResponse
import com.wendelldorta.eventbridge.dto.OutboxStatsResponse
import com.wendelldorta.eventbridge.dto.PageResponse
import com.wendelldorta.eventbridge.repository.OutboxEventRepository
import io.micrometer.core.instrument.Counter
import io.micrometer.core.instrument.MeterRegistry
import org.slf4j.LoggerFactory
import org.springframework.amqp.core.MessageBuilder
import org.springframework.amqp.core.MessageProperties
import org.springframework.amqp.rabbit.core.RabbitTemplate
import org.springframework.beans.factory.annotation.Value
import org.springframework.data.domain.PageRequest
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component
import org.springframework.transaction.annotation.Transactional
import java.nio.charset.StandardCharsets
import java.time.Instant
import java.util.UUID
import java.util.concurrent.ThreadLocalRandom

class OutboxEventNotFoundException(id: UUID) : RuntimeException("Outbox event $id not found")

@Component
class OutboxPublisher(
    private val outboxEventRepository: OutboxEventRepository,
    private val rabbitTemplate: RabbitTemplate,
    private val objectMapper: ObjectMapper,
    meterRegistry: MeterRegistry,
    @Value("\${app.rabbitmq.exchange}") private val exchangeName: String,
    @Value("\${app.rabbitmq.routing-key}") private val defaultRoutingKey: String,
    @Value("\${app.outbox.max-retries:5}") private val maxRetries: Int
) {
    private val log = LoggerFactory.getLogger(javaClass)

    private val publishedCounter: Counter = Counter.builder("eventbridge_outbox_published_total")
        .description("Total number of outbox events successfully published")
        .register(meterRegistry)

    private val failedCounter: Counter = Counter.builder("eventbridge_outbox_failed_total")
        .description("Total number of outbox publish failures")
        .register(meterRegistry)

    @Scheduled(fixedDelayString = "\${app.outbox.poll-interval-ms:2000}")
    @Transactional
    fun publishPendingEvents() {
        val pendingEvents = outboxEventRepository.claimPendingBatch(
            OutboxStatus.PENDING,
            Instant.now(),
            PageRequest.of(0, 50)
        )
        if (pendingEvents.isEmpty()) return

        for (event in pendingEvents) {
            dispatchSingleEvent(event)
        }
    }

    fun dispatchSingleEvent(event: OutboxEvent) {
        try {
            val traceId = extractTraceId(event)
            val routingKey = event.eventType.ifBlank { defaultRoutingKey }
            val message = MessageBuilder
                .withBody(event.payload.toByteArray(StandardCharsets.UTF_8))
                .setContentType(MessageProperties.CONTENT_TYPE_JSON)
                .setContentEncoding(StandardCharsets.UTF_8.name())
                .setMessageId(event.id.toString())
                .setHeader("X-Correlation-Id", traceId)
                .build()

            rabbitTemplate.send(exchangeName, routingKey, message)

            event.status = OutboxStatus.PUBLISHED
            event.publishedAt = Instant.now()
            event.lastError = null
            outboxEventRepository.save(event)
            publishedCounter.increment()
            log.info("Published outbox event id={} type={} aggregateId={} traceId={}", event.id, routingKey, event.aggregateId, traceId)
        } catch (ex: Exception) {
            event.retryCount += 1
            event.lastError = ex.message?.take(500) ?: ex.javaClass.simpleName
            if (event.retryCount >= maxRetries) {
                event.status = OutboxStatus.FAILED
            } else {
                val backoffSeconds = minOf(60L, 1L shl event.retryCount.coerceAtMost(6))
                val jitterMs = ThreadLocalRandom.current().nextLong(0, 500)
                event.nextAttemptAt = Instant.now().plusSeconds(backoffSeconds).plusMillis(jitterMs)
            }
            outboxEventRepository.save(event)
            failedCounter.increment()
            log.error(
                "Failed to publish outbox event id={} retryCount={}/{} status={}: {}",
                event.id, event.retryCount, maxRetries, event.status, event.lastError
            )
        }
    }

    @Transactional(readOnly = true)
    fun getStats(): OutboxStatsResponse {
        val counts = outboxEventRepository.countGroupedByStatus()
            .associate { row -> (row[0] as OutboxStatus) to (row[1] as Number).toLong() }
        return OutboxStatsResponse(
            pending = counts[OutboxStatus.PENDING] ?: 0L,
            published = counts[OutboxStatus.PUBLISHED] ?: 0L,
            failed = counts[OutboxStatus.FAILED] ?: 0L
        )
    }

    @Transactional(readOnly = true)
    fun listEvents(status: OutboxStatus?, page: Int, size: Int): PageResponse<OutboxEventResponse> {
        val pageable = PageRequest.of(page.coerceAtLeast(0), size.coerceIn(1, 100))
        val result = if (status != null) {
            outboxEventRepository.findByStatusOrderByCreatedAtDesc(status, pageable)
        } else {
            outboxEventRepository.findAllByOrderByCreatedAtDesc(pageable)
        }
        return PageResponse(
            items = result.content.map { OutboxEventResponse.from(it) },
            page = result.number,
            size = result.size,
            totalElements = result.totalElements,
            totalPages = result.totalPages
        )
    }

    @Transactional
    fun retryEvent(id: UUID): OutboxEventResponse {
        val event = outboxEventRepository.findById(id).orElseThrow { OutboxEventNotFoundException(id) }
        event.status = OutboxStatus.PENDING
        event.retryCount = 0
        event.lastError = null
        event.publishedAt = null
        event.nextAttemptAt = Instant.now()
        return OutboxEventResponse.from(outboxEventRepository.save(event))
    }

    private fun extractTraceId(event: OutboxEvent): String =
        runCatching {
            objectMapper.readTree(event.payload).path("traceId").asText(event.aggregateId.toString())
        }.getOrDefault(event.aggregateId.toString())
}
