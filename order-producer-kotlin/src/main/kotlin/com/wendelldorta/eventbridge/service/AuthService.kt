package com.wendelldorta.eventbridge.service

import com.wendelldorta.eventbridge.domain.RefreshToken
import com.wendelldorta.eventbridge.repository.RefreshTokenRepository
import com.wendelldorta.eventbridge.security.AuthPrincipal
import com.wendelldorta.eventbridge.security.DemoUserRecord
import com.wendelldorta.eventbridge.security.JwtService
import org.springframework.beans.factory.annotation.Value
import org.springframework.security.crypto.password.PasswordEncoder
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.security.SecureRandom
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.Base64

class InvalidCredentialsException(message: String) : RuntimeException(message)

data class AuthTokensResult(
    val accessToken: String,
    val refreshToken: String,
    val principal: AuthPrincipal
)

@Service
class AuthService(
    private val jwtService: JwtService,
    private val refreshTokenRepository: RefreshTokenRepository,
    private val passwordEncoder: PasswordEncoder,
    @Value("\${app.security.refresh-token-days:7}") private val refreshTokenDays: Long
) {
    private val secureRandom = SecureRandom()

    private val demoUsers: Map<String, DemoUserRecord> = mapOf(
        "admin" to DemoUserRecord(
            username = "admin",
            passwordHash = passwordEncoder.encode("Admin@123"),
            roles = listOf("ADMIN"),
            customerScope = "*"
        ),
        "operator" to DemoUserRecord(
            username = "operator",
            passwordHash = passwordEncoder.encode("Operator@123"),
            roles = listOf("OPERATOR"),
            customerScope = "cust-operator-01"
        ),
        "auditor" to DemoUserRecord(
            username = "auditor",
            passwordHash = passwordEncoder.encode("Auditor@123"),
            roles = listOf("AUDITOR"),
            customerScope = "*"
        )
    )

    @Transactional
    fun login(username: String, rawPassword: String): AuthTokensResult {
        val normalizedUser = username.trim().lowercase()
        val user = demoUsers[normalizedUser]
            ?: throw InvalidCredentialsException("Invalid username or password")

        if (!passwordEncoder.matches(rawPassword, user.passwordHash)) {
            throw InvalidCredentialsException("Invalid username or password")
        }

        val principal = AuthPrincipal(
            username = user.username,
            roles = user.roles,
            customerScope = user.customerScope
        )
        return issueTokenPair(principal)
    }

    @Transactional(noRollbackFor = [InvalidCredentialsException::class])
    fun refresh(rawRefreshToken: String?): AuthTokensResult {
        if (rawRefreshToken.isNullOrBlank()) {
            throw InvalidCredentialsException("Refresh token missing")
        }

        val hash = sha256Hex(rawRefreshToken)
        val stored = refreshTokenRepository.findByTokenHash(hash)
            ?: throw InvalidCredentialsException("Invalid refresh token")

        if (stored.revoked) {
            // Token reuse detection: revoke all active sessions for this user
            val activeTokens = refreshTokenRepository.findAllByUsernameAndRevokedFalse(stored.username)
            activeTokens.forEach { it.revoked = true }
            refreshTokenRepository.saveAll(activeTokens)
            throw InvalidCredentialsException("Refresh token reuse detected; all sessions revoked")
        }

        if (stored.expiresAt.isBefore(Instant.now())) {
            stored.revoked = true
            refreshTokenRepository.save(stored)
            throw InvalidCredentialsException("Refresh token expired")
        }

        val user = demoUsers[stored.username]
            ?: throw InvalidCredentialsException("User no longer active")

        stored.revoked = true
        refreshTokenRepository.save(stored)

        val principal = AuthPrincipal(
            username = user.username,
            roles = user.roles,
            customerScope = user.customerScope
        )
        return issueTokenPair(principal)
    }

    @Transactional
    fun logout(rawRefreshToken: String?) {
        if (rawRefreshToken.isNullOrBlank()) return
        val hash = sha256Hex(rawRefreshToken)
        refreshTokenRepository.findByTokenHash(hash)?.let {
            it.revoked = true
            refreshTokenRepository.save(it)
        }
    }

    private fun issueTokenPair(principal: AuthPrincipal): AuthTokensResult {
        val accessToken = jwtService.generateAccessToken(principal)
        val rawRefresh = generateSecureToken()
        val refreshEntity = RefreshToken(
            username = principal.username,
            tokenHash = sha256Hex(rawRefresh),
            expiresAt = Instant.now().plus(refreshTokenDays, ChronoUnit.DAYS)
        )
        refreshTokenRepository.save(refreshEntity)
        return AuthTokensResult(
            accessToken = accessToken,
            refreshToken = rawRefresh,
            principal = principal
        )
    }

    private fun generateSecureToken(): String {
        val bytes = ByteArray(32)
        secureRandom.nextBytes(bytes)
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
    }

    private fun sha256Hex(value: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(value.toByteArray(StandardCharsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }
}
