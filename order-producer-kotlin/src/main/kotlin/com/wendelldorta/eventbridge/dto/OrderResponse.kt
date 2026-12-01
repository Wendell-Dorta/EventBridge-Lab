package com.wendelldorta.eventbridge.dto

import com.wendelldorta.eventbridge.domain.Order
import com.wendelldorta.eventbridge.domain.OrderStatus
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
