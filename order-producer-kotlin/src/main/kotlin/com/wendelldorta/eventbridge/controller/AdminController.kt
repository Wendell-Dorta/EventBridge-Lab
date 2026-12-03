package com.wendelldorta.eventbridge.controller

import com.wendelldorta.eventbridge.dto.PageResponse
import com.wendelldorta.eventbridge.repository.AppUserRepository
import com.wendelldorta.eventbridge.security.AuthPrincipal
import com.wendelldorta.eventbridge.security.SecurityEventResponse
import com.wendelldorta.eventbridge.security.UpdateUserRequest
import com.wendelldorta.eventbridge.security.UserSummaryResponse
import com.wendelldorta.eventbridge.service.SecurityAuditService
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import org.springframework.data.domain.PageRequest
import org.springframework.http.ResponseEntity
import org.springframework.security.access.prepost.PreAuthorize
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PatchMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import java.util.UUID

class UserNotFoundException(id: UUID) : RuntimeException("User $id not found")

@RestController
@RequestMapping("/api/v1/admin")
@PreAuthorize("hasRole('ADMIN')")
@Tag(name = "Admin & Security Audit", description = "Gestão de usuários, desbloqueio de contas e feed de auditoria de segurança")
class AdminController(
    private val appUserRepository: AppUserRepository,
    private val securityAuditService: SecurityAuditService
) {
    @GetMapping("/users")
    @Operation(summary = "Lista todos os usuários cadastrados")
    fun listUsers(): ResponseEntity<List<UserSummaryResponse>> =
        ResponseEntity.ok(
            appUserRepository.findAllByOrderByCreatedAtAsc(PageRequest.of(0, 200)).content.map { user ->
                UserSummaryResponse(
                    id = user.id,
                    username = user.username,
                    email = user.email,
                    roles = user.roleList(),
                    customerScope = user.customerScope,
                    active = user.active,
                    failedLoginAttempts = user.failedLoginAttempts,
                    lockedUntil = user.lockedUntil,
                    lgpdConsentAt = user.lgpdConsentAt,
                    createdAt = user.createdAt
                )
            }
        )

    @PatchMapping("/users/{id}")
    @Operation(summary = "Atualiza roles, status ativo, escopo ABAC ou desbloqueia usuário")
    fun updateUser(
        @PathVariable id: UUID,
        @RequestBody request: UpdateUserRequest,
        @AuthenticationPrincipal actor: AuthPrincipal
    ): ResponseEntity<UserSummaryResponse> {
        val user = appUserRepository.findById(id).orElseThrow { UserNotFoundException(id) }

        val isSelf = user.username.equals(actor.username, ignoreCase = true)
        request.roles?.let { requestedRoles ->
            val validRoles = requestedRoles.map { it.trim().uppercase() }
                .filter { it in setOf("ADMIN", "OPERATOR", "AUDITOR") }
            if (validRoles.isEmpty()) {
                throw IllegalArgumentException("At least one valid role (ADMIN, OPERATOR, AUDITOR) is required")
            }
            if (isSelf && !validRoles.contains("ADMIN")) {
                throw IllegalStateException("Administrators cannot remove their own ADMIN role")
            }
            user.roles = validRoles.distinct().joinToString(",")
        }
        request.active?.let { activeFlag ->
            if (isSelf && !activeFlag) {
                throw IllegalStateException("Administrators cannot disable their own account")
            }
            user.active = activeFlag
        }
        request.customerScope?.trim()?.takeIf { it.isNotEmpty() }?.let { user.customerScope = it }
        if (request.unlock == true) {
            user.failedLoginAttempts = 0
            user.lockedUntil = null
        }

        val saved = appUserRepository.save(user)
        securityAuditService.record(
            eventType = "ROLE_UPDATED",
            actor = actor.username,
            target = saved.username,
            details = "roles=${saved.roles} active=${saved.active} scope=${saved.customerScope}"
        )

        return ResponseEntity.ok(
            UserSummaryResponse(
                id = saved.id,
                username = saved.username,
                email = saved.email,
                roles = saved.roleList(),
                customerScope = saved.customerScope,
                active = saved.active,
                failedLoginAttempts = saved.failedLoginAttempts,
                lockedUntil = saved.lockedUntil,
                lgpdConsentAt = saved.lgpdConsentAt,
                createdAt = saved.createdAt
            )
        )
    }

    @GetMapping("/security-events")
    @Operation(summary = "Lista eventos de auditoria de segurança paginados")
    fun listSecurityEvents(
        @RequestParam(defaultValue = "0") page: Int,
        @RequestParam(defaultValue = "25") size: Int
    ): ResponseEntity<PageResponse<SecurityEventResponse>> {
        val result = securityAuditService.listEvents(page, size)
        return ResponseEntity.ok(
            PageResponse(
                items = result.content.map {
                    SecurityEventResponse(
                        id = it.id,
                        eventType = it.eventType,
                        actor = it.actor,
                        target = it.target,
                        ipAddress = it.ipAddress,
                        details = it.details,
                        createdAt = it.createdAt
                    )
                },
                page = result.number,
                size = result.size,
                totalElements = result.totalElements,
                totalPages = result.totalPages
            )
        )
    }
}
