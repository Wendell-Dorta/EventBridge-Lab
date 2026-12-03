package com.wendelldorta.eventbridge.repository

import com.wendelldorta.eventbridge.domain.OutboxEvent
import com.wendelldorta.eventbridge.domain.OutboxStatus
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable
import org.springframework.data.jpa.repository.JpaRepository
import java.util.UUID

interface OutboxEventRepository : JpaRepository<OutboxEvent, UUID> {
    fun findTop50ByStatusOrderByCreatedAtAsc(status: OutboxStatus): List<OutboxEvent>
    fun countByStatus(status: OutboxStatus): Long
    fun findByStatusOrderByCreatedAtDesc(status: OutboxStatus, pageable: Pageable): Page<OutboxEvent>
    fun findAllByOrderByCreatedAtDesc(pageable: Pageable): Page<OutboxEvent>
}
