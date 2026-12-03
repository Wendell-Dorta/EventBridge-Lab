package com.wendelldorta.eventbridge.repository

import com.wendelldorta.eventbridge.domain.Order
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.JpaSpecificationExecutor
import java.util.UUID

interface OrderRepository : JpaRepository<Order, UUID>, JpaSpecificationExecutor<Order> {
    fun findByIdempotencyKey(idempotencyKey: String): Order?
    fun findAllByCustomerId(customerId: String): List<Order>
}
