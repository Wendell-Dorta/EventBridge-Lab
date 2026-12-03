package com.wendelldorta.eventbridge.repository

import com.wendelldorta.eventbridge.domain.Order
import com.wendelldorta.eventbridge.domain.OrderStatus
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param
import java.util.UUID

interface OrderRepository : JpaRepository<Order, UUID> {
    fun findByIdempotencyKey(idempotencyKey: String): Order?
    fun findAllByCustomerId(customerId: String): List<Order>

    @Query(
        """
        SELECT o FROM Order o
        WHERE (:customerId IS NULL OR o.customerId = :customerId)
          AND (:status IS NULL OR o.status = :status)
          AND (:search IS NULL OR LOWER(o.customerId) LIKE LOWER(CONCAT('%', :search, '%'))
               OR LOWER(o.idempotencyKey) LIKE LOWER(CONCAT('%', :search, '%')))
        ORDER BY o.createdAt DESC
        """
    )
    fun searchOrders(
        @Param("customerId") customerId: String?,
        @Param("status") status: OrderStatus?,
        @Param("search") search: String?,
        pageable: Pageable
    ): Page<Order>
}
