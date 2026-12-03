package com.wendelldorta.eventbridge.domain

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.Id
import jakarta.persistence.Table
import java.time.Instant
import java.util.UUID

@Entity
@Table(name = "users")
class AppUser(
    @Id
    val id: UUID = UUID.randomUUID(),

    @Column(nullable = false, unique = true, length = 60)
    val username: String,

    @Column(nullable = false, unique = true, length = 120)
    val email: String,

    @Column(name = "password_hash", nullable = false, length = 120)
    var passwordHash: String,

    @Column(nullable = false, length = 120)
    var roles: String,

    @Column(name = "customer_scope", nullable = false, length = 100)
    var customerScope: String,

    @Column(nullable = false)
    var active: Boolean = true,

    @Column(name = "failed_login_attempts", nullable = false)
    var failedLoginAttempts: Int = 0,

    @Column(name = "locked_until")
    var lockedUntil: Instant? = null,

    @Column(name = "lgpd_consent_at", nullable = false)
    val lgpdConsentAt: Instant = Instant.now(),

    @Column(name = "created_at", nullable = false)
    val createdAt: Instant = Instant.now()
) {
    fun roleList(): List<String> =
        roles.split(",").map { it.trim().uppercase() }.filter { it.isNotEmpty() }
}
