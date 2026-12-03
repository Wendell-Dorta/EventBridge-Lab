package com.wendelldorta.eventbridge.repository

import com.wendelldorta.eventbridge.domain.OutboxEvent
import com.wendelldorta.eventbridge.domain.OutboxStatus
import jakarta.persistence.LockModeType
import jakarta.persistence.QueryHint
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Lock
import org.springframework.data.jpa.repository.Query
import org.springframework.data.jpa.repository.QueryHints
import org.springframework.data.repository.query.Param
import java.time.Instant
import java.util.UUID

interface OutboxEventRepository : JpaRepository<OutboxEvent, UUID> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @QueryHints(QueryHint(name = "jakarta.persistence.lock.timeout", value = "-2"))
    @Query(
        """
        SELECT o FROM OutboxEvent o
        WHERE o.status = :status AND o.nextAttemptAt <= :now
        ORDER BY o.createdAt ASC
        """
    )
    fun claimPendingBatch(
        @Param("status") status: OutboxStatus,
        @Param("now") now: Instant,
        pageable: Pageable
    ): List<OutboxEvent>

    @Query("SELECT o.status, COUNT(o) FROM OutboxEvent o GROUP BY o.status")
    fun countGroupedByStatus(): List<Array<Any>>

    fun findByStatusOrderByCreatedAtDesc(status: OutboxStatus, pageable: Pageable): Page<OutboxEvent>
    fun findAllByOrderByCreatedAtDesc(pageable: Pageable): Page<OutboxEvent>
}
