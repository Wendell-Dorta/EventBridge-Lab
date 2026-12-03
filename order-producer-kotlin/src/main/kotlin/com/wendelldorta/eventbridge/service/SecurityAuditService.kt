package com.wendelldorta.eventbridge.service

import com.wendelldorta.eventbridge.domain.SecurityAuditLog
import com.wendelldorta.eventbridge.repository.SecurityAuditLogRepository
import org.springframework.data.domain.Page
import org.springframework.data.domain.PageRequest
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Propagation
import org.springframework.transaction.annotation.Transactional

@Service
class SecurityAuditService(
    private val repository: SecurityAuditLogRepository
) {
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    fun record(
        eventType: String,
        actor: String,
        target: String,
        ipAddress: String = "internal",
        details: String? = null
    ) {
        repository.save(
            SecurityAuditLog(
                eventType = eventType,
                actor = actor.take(60),
                target = target.take(120),
                ipAddress = ipAddress.take(60),
                details = details?.take(500)
            )
        )
    }

    @Transactional(readOnly = true)
    fun listEvents(page: Int, size: Int): Page<SecurityAuditLog> =
        repository.findAllByOrderByCreatedAtDesc(PageRequest.of(page.coerceAtLeast(0), size.coerceIn(1, 100)))
}
