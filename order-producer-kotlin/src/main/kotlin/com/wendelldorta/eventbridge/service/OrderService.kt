package com.wendelldorta.eventbridge.service

import com.fasterxml.jackson.databind.ObjectMapper
import com.wendelldorta.eventbridge.domain.Order
import com.wendelldorta.eventbridge.domain.OrderStatus
import com.wendelldorta.eventbridge.domain.OutboxEvent
import com.wendelldorta.eventbridge.dto.CreateOrderRequest
import com.wendelldorta.eventbridge.dto.OrderCreatedEvent
import com.wendelldorta.eventbridge.dto.OrderResponse
import com.wendelldorta.eventbridge.dto.PageResponse
import com.wendelldorta.eventbridge.repository.OrderRepository
import com.wendelldorta.eventbridge.repository.OutboxEventRepository
import com.wendelldorta.eventbridge.security.AuthPrincipal
import io.micrometer.core.instrument.Counter
import io.micrometer.core.instrument.MeterRegistry
import jakarta.persistence.criteria.Predicate
import org.slf4j.LoggerFactory
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.data.domain.PageRequest
import org.springframework.data.domain.Sort
import org.springframework.data.jpa.domain.Specification
import org.springframework.security.access.AccessDeniedException
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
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
    private val securityAuditService: SecurityAuditService,
    meterRegistry: MeterRegistry
) {
    private val log = LoggerFactory.getLogger(javaClass)

    private val ordersCreatedCounter: Counter = Counter.builder("eventbridge_orders_created_total")
        .description("Total number of orders created")
        .register(meterRegistry)

    @Transactional
    fun createOrder(
        request: CreateOrderRequest,
        rawIdempotencyKey: String?,
        principal: AuthPrincipal
    ): CreateOrderResult {
        val normalizedCustomerId = request.customerId.trim()
        enforceCustomerWriteScope(principal, normalizedCustomerId)

        val idempotencyKey = rawIdempotencyKey?.takeIf { it.isNotBlank() } ?: UUID.randomUUID().toString()

        val existing = orderRepository.findByIdempotencyKey(idempotencyKey)
        if (existing != null) {
            enforceCustomerReadScope(principal, existing.customerId)
            return CreateOrderResult(order = OrderResponse.from(existing), created = false)
        }

        val now = Instant.now()
        val order = Order(
            id = UUID.randomUUID(),
            customerId = normalizedCustomerId,
            amount = request.amount,
            currency = request.currency.uppercase(),
            idempotencyKey = idempotencyKey,
            createdAt = now
        )
        val savedOrder = try {
            orderRepository.saveAndFlush(order)
        } catch (ex: DataIntegrityViolationException) {
            val concurrent = orderRepository.findByIdempotencyKey(idempotencyKey) ?: throw ex
            enforceCustomerReadScope(principal, concurrent.customerId)
            return CreateOrderResult(order = OrderResponse.from(concurrent), created = false)
        }

        val eventId = UUID.randomUUID()
        val eventPayload = OrderCreatedEvent(
            eventId = eventId,
            eventType = "order.created",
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
        log.info(
            "Order created id={} customer={} actor={}",
            savedOrder.id, maskId(savedOrder.customerId), principal.username
        )

        return CreateOrderResult(order = OrderResponse.from(savedOrder), created = true)
    }

    @Transactional
    fun cancelOrder(id: UUID, principal: AuthPrincipal): OrderResponse {
        val order = orderRepository.findById(id).orElseThrow { OrderNotFoundException(id) }
        enforceCustomerWriteScope(principal, order.customerId)

        if (order.status == OrderStatus.CANCELLED) {
            throw IllegalStateException("Order $id is already cancelled")
        }

        val now = Instant.now()
        order.status = OrderStatus.CANCELLED
        val savedOrder = orderRepository.save(order)

        val eventId = UUID.randomUUID()
        val traceId = "cancel-${savedOrder.id}"
        val eventPayload = OrderCreatedEvent(
            eventId = eventId,
            eventType = "order.cancelled",
            occurredAt = now,
            orderId = savedOrder.id,
            customerId = savedOrder.customerId,
            amount = savedOrder.amount,
            currency = savedOrder.currency,
            traceId = traceId
        )

        outboxEventRepository.save(
            OutboxEvent(
                id = eventId,
                aggregateId = savedOrder.id,
                eventType = eventPayload.eventType,
                payload = objectMapper.writeValueAsString(eventPayload),
                createdAt = now
            )
        )

        securityAuditService.record(
            eventType = "ORDER_CANCELLED",
            actor = principal.username,
            target = savedOrder.id.toString(),
            details = "Cancelled order for customer ${maskId(savedOrder.customerId)}"
        )

        return OrderResponse.from(savedOrder)
    }

    @Transactional(readOnly = true)
    fun getOrder(id: UUID, principal: AuthPrincipal): OrderResponse {
        val order = orderRepository.findById(id).orElseThrow { OrderNotFoundException(id) }
        enforceCustomerReadScope(principal, order.customerId)
        return OrderResponse.from(order)
    }

    @Transactional(readOnly = true)
    fun listOrders(
        principal: AuthPrincipal,
        page: Int,
        size: Int,
        status: OrderStatus?,
        search: String?
    ): PageResponse<OrderResponse> {
        val customerFilter = if (principal.isAdmin() || principal.isAuditor() || principal.customerScope == "*") {
            null
        } else {
            principal.customerScope
        }
        val normalizedSearch = search?.trim()?.takeIf { it.isNotEmpty() }
        val spec = Specification<Order> { root, _, cb ->
            val predicates = mutableListOf<Predicate>()
            if (customerFilter != null) {
                predicates += cb.equal(root.get<String>("customerId"), customerFilter)
            }
            if (status != null) {
                predicates += cb.equal(root.get<OrderStatus>("status"), status)
            }
            if (normalizedSearch != null) {
                val pattern = "%${normalizedSearch.lowercase()}%"
                predicates += cb.or(
                    cb.like(cb.lower(root.get("customerId")), pattern),
                    cb.like(cb.lower(root.get("idempotencyKey")), pattern)
                )
            }
            cb.and(*predicates.toTypedArray())
        }
        val result = orderRepository.findAll(
            spec,
            PageRequest.of(
                page.coerceAtLeast(0),
                size.coerceIn(1, 100),
                Sort.by(Sort.Direction.DESC, "createdAt")
            )
        )
        return PageResponse(
            items = result.content.map { OrderResponse.from(it) },
            page = result.number,
            size = result.size,
            totalElements = result.totalElements,
            totalPages = result.totalPages
        )
    }

    @Transactional
    fun anonymizeCustomer(customerId: String, actor: String): Pair<Int, String> {
        val normalized = customerId.trim()
        val anonymized = "ANON-${sha256Prefix(normalized)}"
        val orders = orderRepository.findAllByCustomerId(normalized)
        orders.forEach { it.customerId = anonymized }
        orderRepository.saveAll(orders)
        securityAuditService.record(
            eventType = "LGPD_ANONYMIZED",
            actor = actor,
            target = maskId(normalized),
            details = "Anonymized ${orders.size} order(s) to $anonymized"
        )
        log.info("LGPD anonymization applied count={} target={} anonymized={}", orders.size, maskId(normalized), anonymized)
        return Pair(orders.size, anonymized)
    }

    private fun enforceCustomerWriteScope(principal: AuthPrincipal, targetCustomerId: String) {
        if (!principal.isAdmin() && principal.customerScope != targetCustomerId) {
            throw AccessDeniedException("Operator can only modify orders for scope ${principal.customerScope}")
        }
    }

    private fun enforceCustomerReadScope(principal: AuthPrincipal, targetCustomerId: String) {
        if (!principal.isAdmin() && !principal.isAuditor() && principal.customerScope != targetCustomerId) {
            throw AccessDeniedException("Access restricted to customer scope ${principal.customerScope}")
        }
    }

    private fun maskId(value: String): String =
        if (value.length <= 4) "***" else "${value.take(2)}***${value.takeLast(2)}"

    private fun sha256Prefix(value: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(value.toByteArray(StandardCharsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }.take(12)
    }
}
