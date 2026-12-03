package com.wendelldorta.eventbridge.controller

import com.wendelldorta.eventbridge.domain.OrderStatus
import com.wendelldorta.eventbridge.domain.OutboxStatus
import com.wendelldorta.eventbridge.dto.CreateOrderRequest
import com.wendelldorta.eventbridge.dto.OrderResponse
import com.wendelldorta.eventbridge.dto.OutboxEventResponse
import com.wendelldorta.eventbridge.dto.OutboxStatsResponse
import com.wendelldorta.eventbridge.dto.PageResponse
import com.wendelldorta.eventbridge.security.AuthPrincipal
import com.wendelldorta.eventbridge.service.OrderService
import com.wendelldorta.eventbridge.service.OutboxPublisher
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import jakarta.validation.Valid
import org.springframework.http.ResponseEntity
import org.springframework.security.access.prepost.PreAuthorize
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestHeader
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import java.net.URI
import java.util.UUID

@RestController
@RequestMapping("/api/v1")
@Tag(name = "Orders & Outbox", description = "Gerenciamento idempotente de pedidos e monitoramento do Transactional Outbox")
class OrderController(
    private val orderService: OrderService,
    private val outboxPublisher: OutboxPublisher
) {
    @PostMapping("/orders")
    @PreAuthorize("hasAnyRole('ADMIN', 'OPERATOR')")
    @Operation(summary = "Cria um pedido com persistência atômica no Transactional Outbox")
    fun createOrder(
        @Valid @RequestBody request: CreateOrderRequest,
        @RequestHeader(name = "Idempotency-Key", required = false) idempotencyKey: String?,
        @AuthenticationPrincipal principal: AuthPrincipal
    ): ResponseEntity<OrderResponse> {
        val result = orderService.createOrder(request, idempotencyKey, principal)
        return if (result.created) {
            ResponseEntity
                .created(URI.create("/api/v1/orders/${result.order.id}"))
                .body(result.order)
        } else {
            ResponseEntity.ok(result.order)
        }
    }

    @PostMapping("/orders/{id}/cancel")
    @PreAuthorize("hasAnyRole('ADMIN', 'OPERATOR')")
    @Operation(summary = "Cancela um pedido e publica evento order.cancelled via Outbox")
    fun cancelOrder(
        @PathVariable id: UUID,
        @AuthenticationPrincipal principal: AuthPrincipal
    ): ResponseEntity<OrderResponse> =
        ResponseEntity.ok(orderService.cancelOrder(id, principal))

    @GetMapping("/orders/{id}")
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "Busca um pedido por ID respeitando escopo ABAC")
    fun getOrder(
        @PathVariable id: UUID,
        @AuthenticationPrincipal principal: AuthPrincipal
    ): ResponseEntity<OrderResponse> =
        ResponseEntity.ok(orderService.getOrder(id, principal))

    @GetMapping("/orders")
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "Lista pedidos paginados com filtro de status e busca")
    fun listOrders(
        @AuthenticationPrincipal principal: AuthPrincipal,
        @RequestParam(defaultValue = "0") page: Int,
        @RequestParam(defaultValue = "20") size: Int,
        @RequestParam(required = false) status: OrderStatus?,
        @RequestParam(required = false) search: String?
    ): ResponseEntity<PageResponse<OrderResponse>> =
        ResponseEntity.ok(orderService.listOrders(principal, page, size, status, search))

    @GetMapping("/outbox/stats")
    @PreAuthorize("hasAnyRole('ADMIN', 'AUDITOR')")
    @Operation(summary = "Retorna contagem de eventos no Outbox por status")
    fun getOutboxStats(): ResponseEntity<OutboxStatsResponse> =
        ResponseEntity.ok(outboxPublisher.getStats())

    @GetMapping("/outbox/events")
    @PreAuthorize("hasAnyRole('ADMIN', 'AUDITOR')")
    @Operation(summary = "Lista eventos do Outbox paginados por status")
    fun listOutboxEvents(
        @RequestParam(required = false) status: OutboxStatus?,
        @RequestParam(defaultValue = "0") page: Int,
        @RequestParam(defaultValue = "20") size: Int
    ): ResponseEntity<PageResponse<OutboxEventResponse>> =
        ResponseEntity.ok(outboxPublisher.listEvents(status, page, size))

    @PostMapping("/outbox/{id}/retry")
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Recoloca um evento do Outbox em fila PENDING para reprocessamento")
    fun retryOutboxEvent(@PathVariable id: UUID): ResponseEntity<OutboxEventResponse> =
        ResponseEntity.ok(outboxPublisher.retryEvent(id))
}
