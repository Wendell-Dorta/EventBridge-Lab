package com.wendelldorta.eventbridge.repository

import com.wendelldorta.eventbridge.domain.RefreshToken
import org.springframework.data.jpa.repository.JpaRepository
import java.util.UUID

interface RefreshTokenRepository : JpaRepository<RefreshToken, UUID> {
    fun findByTokenHash(tokenHash: String): RefreshToken?
    fun findAllByUsernameAndRevokedFalse(username: String): List<RefreshToken>
}
