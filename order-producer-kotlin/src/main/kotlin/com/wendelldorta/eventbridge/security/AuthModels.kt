package com.wendelldorta.eventbridge.security

import jakarta.validation.constraints.NotBlank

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
    val username: String,

    @field:NotBlank(message = "password is required")
    val password: String
)

data class UserProfileResponse(
    val username: String,
    val roles: List<String>,
    val customerScope: String
)

data class DemoUserRecord(
    val username: String,
    val passwordHash: String,
    val roles: List<String>,
    val customerScope: String
)
