package com.wendelldorta.eventbridge.service

import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule
import com.fasterxml.jackson.module.kotlin.registerKotlinModule
import com.wendelldorta.eventbridge.domain.Order
import com.wendelldorta.eventbridge.domain.OrderStatus
import com.wendelldorta.eventbridge.domain.OutboxEvent
import com.wendelldorta.eventbridge.domain.OutboxStatus
import com.wendelldorta.eventbridge.dto.CreateOrderRequest
import com.wendelldorta.eventbridge.repository.OrderRepository
import com.wendelldorta.eventbridge.repository.OutboxEventRepository
import com.wendelldorta.eventbridge.security.AuthPrincipal
import io.micrometer.core.instrument.simple.SimpleMeterRegistry
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.mockito.kotlin.any
import org.mockito.kotlin.argumentCaptor
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.security.access.AccessDeniedException
import java.math.BigDecimal
import java.util.Optional

class OrderServiceTest {

    private val orderRepository: OrderRepository = mock()
    private val outboxEventRepository: OutboxEventRepository = mock()
    private val securityAuditService: SecurityAuditService = mock()
    private val objectMapper = ObjectMapper()
        .registerKotlinModule()
        .registerModule(JavaTimeModule())
    private val meterRegistry = SimpleMeterRegistry()

    private val adminPrincipal = AuthPrincipal("admin", listOf("ADMIN"), "*")
    private val operatorPrincipal = AuthPrincipal("operator", listOf("OPERATOR"), "cust-operator-01")

    private val orderService = OrderService(
        orderRepository = orderRepository,
        outboxEventRepository = outboxEventRepository,
        objectMapper = objectMapper,
        securityAuditService = securityAuditService,
        meterRegistry = meterRegistry
    )

    @Test
    fun `should persist order and outbox event atomically when idempotency key is new`() {
        val request = CreateOrderRequest(
            customerId = "cust-123",
            amount = BigDecimal("199.90"),
            currency = "BRL"
        )
        whenever(orderRepository.findByIdempotencyKey("idem-1")).thenReturn(null)
        whenever(orderRepository.saveAndFlush(any<Order>())).thenAnswer { it.arguments[0] as Order }
        whenever(outboxEventRepository.save(any<OutboxEvent>())).thenAnswer { it.arguments[0] as OutboxEvent }

        val result = orderService.createOrder(request, "idem-1", adminPrincipal)

        assertTrue(result.created)
        assertEquals("cust-123", result.order.customerId)
        assertEquals("idem-1", result.order.idempotencyKey)

        val outboxCaptor = argumentCaptor<OutboxEvent>()
        verify(outboxEventRepository).save(outboxCaptor.capture())
        val savedOutbox = outboxCaptor.firstValue
        assertEquals(OutboxStatus.PENDING, savedOutbox.status)
        assertEquals("order.created", savedOutbox.eventType)
        assertEquals(result.order.id, savedOutbox.aggregateId)

        val jsonTree = objectMapper.readTree(savedOutbox.payload)
        assertEquals("1.0", jsonTree.get("schemaVersion").asText())
        assertEquals("cust-123", jsonTree.get("customerId").asText())
        assertEquals("idem-1", jsonTree.get("traceId").asText())
    }

    @Test
    fun `should return existing order without duplicating outbox event on repeated idempotency key`() {
        val existingOrder = Order(
            customerId = "cust-999",
            amount = BigDecimal("50.00"),
            currency = "USD",
            idempotencyKey = "idem-dup"
        )
        whenever(orderRepository.findByIdempotencyKey("idem-dup")).thenReturn(existingOrder)

        val request = CreateOrderRequest(
            customerId = "cust-999",
            amount = BigDecimal("50.00"),
            currency = "USD"
        )
        val result = orderService.createOrder(request, "idem-dup", adminPrincipal)

        assertFalse(result.created)
        assertEquals(existingOrder.id, result.order.id)
        verify(orderRepository, never()).save(any())
        verify(outboxEventRepository, never()).save(any())
    }

    @Test
    fun `should block operator from creating order outside their customerScope`() {
        val request = CreateOrderRequest(
            customerId = "cust-other-99",
            amount = BigDecimal("75.00"),
            currency = "BRL"
        )

        assertThrows(AccessDeniedException::class.java) {
            orderService.createOrder(request, "idem-abac", operatorPrincipal)
        }
        verify(orderRepository, never()).save(any())
    }

    @Test
    fun `should cancel order and emit order cancelled outbox event`() {
        val order = Order(
            customerId = "cust-operator-01",
            amount = BigDecimal("120.00"),
            currency = "BRL",
            idempotencyKey = "idem-cancel"
        )
        whenever(orderRepository.findById(order.id)).thenReturn(Optional.of(order))
        whenever(orderRepository.save(any<Order>())).thenAnswer { it.arguments[0] as Order }
        whenever(outboxEventRepository.save(any<OutboxEvent>())).thenAnswer { it.arguments[0] as OutboxEvent }

        val updated = orderService.cancelOrder(order.id, operatorPrincipal)

        assertEquals(OrderStatus.CANCELLED, updated.status)
        val outboxCaptor = argumentCaptor<OutboxEvent>()
        verify(outboxEventRepository).save(outboxCaptor.capture())
        assertEquals("order.cancelled", outboxCaptor.firstValue.eventType)
    }

    @Test
    fun `should recover idempotently when concurrent request triggers DataIntegrityViolationException`() {
        val existingOrder = Order(
            customerId = "cust-race-01",
            amount = BigDecimal("88.00"),
            currency = "BRL",
            idempotencyKey = "idem-race"
        )
        whenever(orderRepository.findByIdempotencyKey("idem-race"))
            .thenReturn(null)
            .thenReturn(existingOrder)
        whenever(orderRepository.saveAndFlush(any<Order>()))
            .thenThrow(DataIntegrityViolationException("ux_orders_idempotency_key"))

        val request = CreateOrderRequest(
            customerId = "cust-race-01",
            amount = BigDecimal("88.00"),
            currency = "BRL"
        )
        val result = orderService.createOrder(request, "idem-race", adminPrincipal)

        assertFalse(result.created)
        assertEquals(existingOrder.id, result.order.id)
        verify(outboxEventRepository, never()).save(any())
    }
}
