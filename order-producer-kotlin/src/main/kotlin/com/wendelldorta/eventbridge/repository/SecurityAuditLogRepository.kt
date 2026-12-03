package com.wendelldorta.eventbridge.repository

import com.wendelldorta.eventbridge.domain.SecurityAuditLog
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable
import org.springframework.data.jpa.repository.JpaRepository
import java.util.UUID

interface SecurityAuditLogRepository : JpaRepository<SecurityAuditLog, UUID> {
    fun findAllByOrderByCreatedAtDesc(pageable: Pageable): Page<SecurityAuditLog>
}
