package com.wendelldorta.eventbridge.controller

import com.wendelldorta.eventbridge.dto.CreateOrderRequest
import com.wendelldorta.eventbridge.dto.OrderResponse
import com.wendelldorta.eventbridge.dto.OutboxStatsResponse
import com.wendelldorta.eventbridge.service.OrderService
import com.wendelldorta.eventbridge.service.OutboxPublisher
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import jakarta.validation.Valid
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestHeader
import org.springframework.web.bind.annotation.RequestMapping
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
    @Operation(summary = "Cria um pedido com persistência atômica no Transactional Outbox")
    fun createOrder(
        @Valid @RequestBody request: CreateOrderRequest,
        @RequestHeader(name = "Idempotency-Key", required = false) idempotencyKey: String?
    ): ResponseEntity<OrderResponse> {
        val result = orderService.createOrder(request, idempotencyKey)
        return if (result.created) {
            ResponseEntity
                .created(URI.create("/api/v1/orders/${result.order.id}"))
                .body(result.order)
        } else {
            ResponseEntity.ok(result.order)
        }
    }

    @GetMapping("/orders/{id}")
    @Operation(summary = "Busca um pedido por ID")
    fun getOrder(@PathVariable id: UUID): ResponseEntity<OrderResponse> =
        ResponseEntity.ok(orderService.getOrder(id))

    @GetMapping("/orders")
    @Operation(summary = "Lista todos os pedidos cadastrados")
    fun listOrders(): ResponseEntity<List<OrderResponse>> =
        ResponseEntity.ok(orderService.listOrders())

    @GetMapping("/outbox/stats")
    @Operation(summary = "Retorna contagem de eventos no Outbox por status")
    fun getOutboxStats(): ResponseEntity<OutboxStatsResponse> =
        ResponseEntity.ok(outboxPublisher.getStats())
}
