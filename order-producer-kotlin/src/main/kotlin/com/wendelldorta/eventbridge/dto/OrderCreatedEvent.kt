package com.wendelldorta.eventbridge.dto

import java.math.BigDecimal
import java.time.Instant
import java.util.UUID

data class OrderCreatedEvent(
    val eventId: UUID,
    val schemaVersion: String = "1.0",
    val eventType: String = "order.created",
    val occurredAt: Instant,
    val orderId: UUID,
    val customerId: String,
    val amount: BigDecimal,
    val currency: String,
    val traceId: String
)
