package com.wendelldorta.eventbridge.security

import jakarta.validation.constraints.AssertTrue
import jakarta.validation.constraints.Email
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.Pattern
import jakarta.validation.constraints.Size
import java.time.Instant
import java.util.UUID

data class AuthPrincipal(
    val username: String,
    val roles: List<String>,
    val customerScope: String
) {
    fun isAdmin(): Boolean = roles.contains("ADMIN")
    fun isAuditor(): Boolean = roles.contains("AUDITOR")
}

data class LoginRequest(
    @field:NotBlank(message = "username is required")
    @field:Size(max = 60)
    val username: String,

    @field:NotBlank(message = "password is required")
    @field:Size(max = 72, message = "password must not exceed 72 characters")
    val password: String
)

data class RegisterRequest(
    @field:NotBlank(message = "username is required")
    @field:Size(min = 3, max = 40, message = "username must be between 3 and 40 characters")
    @field:Pattern(
        regexp = "^[a-zA-Z0-9._-]+$",
        message = "username must contain only letters, digits, dots, underscores, or hyphens"
    )
    val username: String,

    @field:NotBlank(message = "email is required")
    @field:Email(message = "email must be valid")
    @field:Size(max = 120)
    val email: String,

    @field:NotBlank(message = "password is required")
    @field:Pattern(
        regexp = "^(?=.*[a-z])(?=.*[A-Z])(?=.*\\d)(?=.*[^A-Za-z0-9]).{10,72}$",
        message = "password must have 10+ chars with uppercase, lowercase, digit, and special character"
    )
    val password: String,

    @field:AssertTrue(message = "LGPD consent is required")
    val lgpdConsentAccepted: Boolean
)

data class UserProfileResponse(
    val username: String,
    val roles: List<String>,
    val customerScope: String
)

data class UserSummaryResponse(
    val id: UUID,
    val username: String,
    val email: String,
    val roles: List<String>,
    val customerScope: String,
    val active: Boolean,
    val failedLoginAttempts: Int,
    val lockedUntil: Instant?,
    val lgpdConsentAt: Instant,
    val createdAt: Instant
)

data class UpdateUserRequest(
    val roles: List<String>? = null,
    val active: Boolean? = null,
    val customerScope: String? = null,
    val unlock: Boolean? = null
)

data class SecurityEventResponse(
    val id: UUID,
    val eventType: String,
    val actor: String,
    val target: String,
    val ipAddress: String,
    val details: String?,
    val createdAt: Instant
)
