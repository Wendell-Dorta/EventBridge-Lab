package com.wendelldorta.eventbridge.dto

import com.wendelldorta.eventbridge.domain.Order
import com.wendelldorta.eventbridge.domain.OrderStatus
import com.wendelldorta.eventbridge.domain.OutboxEvent
import com.wendelldorta.eventbridge.domain.OutboxStatus
import java.math.BigDecimal
import java.time.Instant
import java.util.UUID

data class OrderResponse(
    val id: UUID,
    val customerId: String,
    val amount: BigDecimal,
    val currency: String,
    val status: OrderStatus,
    val idempotencyKey: String,
    val createdAt: Instant
) {
    companion object {
        fun from(order: Order): OrderResponse = OrderResponse(
            id = order.id,
            customerId = order.customerId,
            amount = order.amount,
            currency = order.currency,
            status = order.status,
            idempotencyKey = order.idempotencyKey,
            createdAt = order.createdAt
        )
    }
}

data class OutboxStatsResponse(
    val pending: Long,
    val published: Long,
    val failed: Long
)

data class OutboxEventResponse(
    val id: UUID,
    val aggregateId: UUID,
    val eventType: String,
    val status: OutboxStatus,
    val retryCount: Int,
    val lastError: String?,
    val createdAt: Instant,
    val publishedAt: Instant?
) {
    companion object {
        fun from(event: OutboxEvent): OutboxEventResponse = OutboxEventResponse(
            id = event.id,
            aggregateId = event.aggregateId,
            eventType = event.eventType,
            status = event.status,
            retryCount = event.retryCount,
            lastError = event.lastError,
            createdAt = event.createdAt,
            publishedAt = event.publishedAt
        )
    }
}

data class PageResponse<T>(
    val items: List<T>,
    val page: Int,
    val size: Int,
    val totalElements: Long,
    val totalPages: Int
)
