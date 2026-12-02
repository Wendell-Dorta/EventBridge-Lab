package com.wendelldorta.eventbridge.controller

import com.wendelldorta.eventbridge.service.OrderService
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import org.springframework.http.ResponseEntity
import org.springframework.security.access.prepost.PreAuthorize
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

data class AnonymizationResponse(
    val anonymizedRecords: Int,
    val anonymizedIdentifier: String
)

@RestController
@RequestMapping("/api/v1/privacy")
@Tag(name = "LGPD Privacy", description = "Anonimização de dados de titulares em conformidade com a LGPD")
class PrivacyController(
    private val orderService: OrderService
) {
    @DeleteMapping("/customers/{customerId}")
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Anonimiza pedidos de um customerId (Art. 18 LGPD)")
    fun anonymizeCustomer(@PathVariable customerId: String): ResponseEntity<AnonymizationResponse> {
        val result = orderService.anonymizeCustomer(customerId)
        return ResponseEntity.ok(AnonymizationResponse(result.first, result.second))
    }
}
