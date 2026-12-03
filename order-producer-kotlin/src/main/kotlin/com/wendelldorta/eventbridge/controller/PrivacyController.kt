package com.wendelldorta.eventbridge.controller

import com.wendelldorta.eventbridge.dto.OrderResponse
import com.wendelldorta.eventbridge.repository.AppUserRepository
import com.wendelldorta.eventbridge.security.AuthPrincipal
import com.wendelldorta.eventbridge.service.OrderService
import com.wendelldorta.eventbridge.service.SecurityAuditService
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import org.springframework.http.ResponseEntity
import org.springframework.security.access.prepost.PreAuthorize
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController
import java.time.Instant

data class AnonymizationResponse(
    val anonymizedRecords: Int,
    val anonymizedIdentifier: String
)

data class MyLgpdDataResponse(
    val username: String,
    val email: String?,
    val roles: List<String>,
    val customerScope: String,
    val lgpdConsentAt: Instant?,
    val orders: List<OrderResponse>,
    val exportedAt: Instant
)

@RestController
@RequestMapping("/api/v1/privacy")
@Tag(name = "LGPD Privacy", description = "Portabilidade e anonimização de dados de titulares (Art. 18 LGPD)")
class PrivacyController(
    private val orderService: OrderService,
    private val appUserRepository: AppUserRepository,
    private val securityAuditService: SecurityAuditService
) {
    @GetMapping("/my-data")
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "Exporta dados do usuário autenticado e seus pedidos (Art. 18 LGPD)")
    fun exportMyData(@AuthenticationPrincipal principal: AuthPrincipal): ResponseEntity<MyLgpdDataResponse> {
        val user = appUserRepository.findByUsernameIgnoreCase(principal.username)
        val orders = orderService.listOrders(principal, 0, 100, null, null).items
        securityAuditService.record(
            eventType = "LGPD_DATA_EXPORTED",
            actor = principal.username,
            target = principal.username,
            details = "Exported ${orders.size} order(s)"
        )
        return ResponseEntity.ok(
            MyLgpdDataResponse(
                username = principal.username,
                email = user?.email,
                roles = principal.roles,
                customerScope = principal.customerScope,
                lgpdConsentAt = user?.lgpdConsentAt,
                orders = orders,
                exportedAt = Instant.now()
            )
        )
    }

    @DeleteMapping("/customers/{customerId}")
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Anonimiza pedidos de um customerId (Art. 18 LGPD)")
    fun anonymizeCustomer(
        @PathVariable customerId: String,
        @AuthenticationPrincipal principal: AuthPrincipal
    ): ResponseEntity<AnonymizationResponse> {
        val result = orderService.anonymizeCustomer(customerId, principal.username)
        return ResponseEntity.ok(AnonymizationResponse(result.first, result.second))
    }
}
