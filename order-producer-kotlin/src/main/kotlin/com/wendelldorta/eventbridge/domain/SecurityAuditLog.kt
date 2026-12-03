package com.wendelldorta.eventbridge.domain

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.Id
import jakarta.persistence.Table
import java.time.Instant
import java.util.UUID

@Entity
@Table(name = "security_audit_logs")
class SecurityAuditLog(
    @Id
    val id: UUID = UUID.randomUUID(),

    @Column(name = "event_type", nullable = false, length = 60)
    val eventType: String,

    @Column(nullable = false, length = 60)
    val actor: String,

    @Column(nullable = false, length = 120)
    val target: String,

    @Column(name = "ip_address", nullable = false, length = 60)
    val ipAddress: String,

    @Column(columnDefinition = "TEXT")
    val details: String? = null,

    @Column(name = "created_at", nullable = false)
    val createdAt: Instant = Instant.now()
)
