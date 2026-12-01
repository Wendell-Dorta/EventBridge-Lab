package com.wendelldorta.eventbridge.service

import com.fasterxml.jackson.databind.ObjectMapper
import com.wendelldorta.eventbridge.domain.Order
import com.wendelldorta.eventbridge.domain.OutboxEvent
import com.wendelldorta.eventbridge.dto.CreateOrderRequest
import com.wendelldorta.eventbridge.dto.OrderCreatedEvent
import com.wendelldorta.eventbridge.dto.OrderResponse
import com.wendelldorta.eventbridge.repository.OrderRepository
import com.wendelldorta.eventbridge.repository.OutboxEventRepository
import io.micrometer.core.instrument.Counter
import io.micrometer.core.instrument.MeterRegistry
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Instant
import java.util.UUID

data class CreateOrderResult(
    val order: OrderResponse,
    val created: Boolean
)

class OrderNotFoundException(id: UUID) : RuntimeException("Order $id not found")

@Service
class OrderService(
    private val orderRepository: OrderRepository,
    private val outboxEventRepository: OutboxEventRepository,
    private val objectMapper: ObjectMapper,
    meterRegistry: MeterRegistry
) {
    private val ordersCreatedCounter: Counter = Counter.builder("eventbridge_orders_created_total")
        .description("Total number of orders created")
        .register(meterRegistry)

    @Transactional
    fun createOrder(request: CreateOrderRequest, rawIdempotencyKey: String?): CreateOrderResult {
        val idempotencyKey = rawIdempotencyKey?.takeIf { it.isNotBlank() } ?: UUID.randomUUID().toString()

        val existing = orderRepository.findByIdempotencyKey(idempotencyKey)
        if (existing != null) {
            return CreateOrderResult(order = OrderResponse.from(existing), created = false)
        }

        val now = Instant.now()
        val order = Order(
            id = UUID.randomUUID(),
            customerId = request.customerId.trim(),
            amount = request.amount,
            currency = request.currency.uppercase(),
            idempotencyKey = idempotencyKey,
            createdAt = now
        )
        val savedOrder = orderRepository.save(order)

        val eventId = UUID.randomUUID()
        val eventPayload = OrderCreatedEvent(
            eventId = eventId,
            occurredAt = now,
            orderId = savedOrder.id,
            customerId = savedOrder.customerId,
            amount = savedOrder.amount,
            currency = savedOrder.currency,
            traceId = idempotencyKey
        )

        val outboxEvent = OutboxEvent(
            id = eventId,
            aggregateId = savedOrder.id,
            eventType = eventPayload.eventType,
            payload = objectMapper.writeValueAsString(eventPayload),
            createdAt = now
        )
        outboxEventRepository.save(outboxEvent)
        ordersCreatedCounter.increment()

        return CreateOrderResult(order = OrderResponse.from(savedOrder), created = true)
    }

    @Transactional(readOnly = true)
    fun getOrder(id: UUID): OrderResponse {
        val order = orderRepository.findById(id).orElseThrow { OrderNotFoundException(id) }
        return OrderResponse.from(order)
    }

    @Transactional(readOnly = true)
    fun listOrders(): List<OrderResponse> =
        orderRepository.findAll().map { OrderResponse.from(it) }
}
