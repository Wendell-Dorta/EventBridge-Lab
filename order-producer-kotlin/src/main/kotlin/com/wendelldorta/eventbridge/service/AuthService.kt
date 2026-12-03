package com.wendelldorta.eventbridge.service

import com.wendelldorta.eventbridge.domain.AppUser
import com.wendelldorta.eventbridge.domain.RefreshToken
import com.wendelldorta.eventbridge.repository.AppUserRepository
import com.wendelldorta.eventbridge.repository.RefreshTokenRepository
import com.wendelldorta.eventbridge.security.AuthPrincipal
import com.wendelldorta.eventbridge.security.JwtService
import com.wendelldorta.eventbridge.security.RegisterRequest
import org.springframework.beans.factory.annotation.Value
import org.springframework.scheduling.annotation.Scheduled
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
class AccountLockedException(message: String) : RuntimeException(message)
class DuplicateUserException(message: String) : RuntimeException(message)

data class AuthTokensResult(
    val accessToken: String,
    val refreshToken: String,
    val principal: AuthPrincipal
)

@Service
class AuthService(
    private val appUserRepository: AppUserRepository,
    private val refreshTokenRepository: RefreshTokenRepository,
    private val jwtService: JwtService,
    private val passwordEncoder: PasswordEncoder,
    private val securityAuditService: SecurityAuditService,
    @Value("\${app.security.refresh-token-days:7}") private val refreshTokenDays: Long
) {
    private val secureRandom = SecureRandom()
    private val dummyBcryptHash: String by lazy {
        passwordEncoder.encode("EventBridgeDummyTimingGuard!123")
    }

    companion object {
        const val MAX_FAILED_ATTEMPTS = 5
        const val LOCK_MINUTES = 15L
    }

    @Transactional
    fun register(request: RegisterRequest, ipAddress: String = "unknown"): AuthTokensResult {
        val username = request.username.trim().lowercase()
        val email = request.email.trim().lowercase()

        if (appUserRepository.existsByUsernameIgnoreCase(username)) {
            throw DuplicateUserException("Username is already registered")
        }
        if (appUserRepository.existsByEmailIgnoreCase(email)) {
            throw DuplicateUserException("Email is already registered")
        }

        val user = AppUser(
            username = username,
            email = email,
            passwordHash = passwordEncoder.encode(request.password),
            roles = "OPERATOR",
            customerScope = "cust-$username",
            active = true,
            lgpdConsentAt = Instant.now()
        )
        val saved = appUserRepository.save(user)
        securityAuditService.record(
            eventType = "USER_REGISTERED",
            actor = saved.username,
            target = saved.username,
            ipAddress = ipAddress,
            details = "Self-registered OPERATOR with scope ${saved.customerScope}"
        )

        return issueTokenPair(AuthPrincipal(saved.username, saved.roleList(), saved.customerScope))
    }

    @Transactional(noRollbackFor = [InvalidCredentialsException::class, AccountLockedException::class])
    fun login(username: String, rawPassword: String, ipAddress: String = "unknown"): AuthTokensResult {
        val normalizedUser = username.trim().lowercase()
        val user = appUserRepository.findByUsernameIgnoreCase(normalizedUser)
            ?: run {
                passwordEncoder.matches(rawPassword, dummyBcryptHash)
                securityAuditService.record("LOGIN_FAILED", normalizedUser, normalizedUser, ipAddress, "Unknown user")
                throw InvalidCredentialsException("Invalid username or password")
            }

        if (!user.active) {
            passwordEncoder.matches(rawPassword, dummyBcryptHash)
            securityAuditService.record("LOGIN_FAILED", user.username, user.username, ipAddress, "User disabled")
            throw InvalidCredentialsException("Invalid username or password")
        }

        val now = Instant.now()
        val lockedUntil = user.lockedUntil
        if (lockedUntil != null && lockedUntil.isAfter(now)) {
            throw AccountLockedException("Account temporarily locked due to multiple failed login attempts")
        }

        if (!passwordEncoder.matches(rawPassword, user.passwordHash)) {
            user.failedLoginAttempts += 1
            if (user.failedLoginAttempts >= MAX_FAILED_ATTEMPTS) {
                user.lockedUntil = now.plus(LOCK_MINUTES, ChronoUnit.MINUTES)
                appUserRepository.save(user)
                securityAuditService.record(
                    "ACCOUNT_LOCKED",
                    user.username,
                    user.username,
                    ipAddress,
                    "Locked for $LOCK_MINUTES minutes after $MAX_FAILED_ATTEMPTS failed attempts"
                )
                throw AccountLockedException("Account locked for $LOCK_MINUTES minutes due to repeated failed attempts")
            }
            appUserRepository.save(user)
            securityAuditService.record(
                "LOGIN_FAILED",
                user.username,
                user.username,
                ipAddress,
                "Attempt ${user.failedLoginAttempts}/$MAX_FAILED_ATTEMPTS"
            )
            throw InvalidCredentialsException("Invalid username or password")
        }

        if (user.failedLoginAttempts > 0 || user.lockedUntil != null) {
            user.failedLoginAttempts = 0
            user.lockedUntil = null
            appUserRepository.save(user)
        }

        securityAuditService.record("LOGIN_SUCCESS", user.username, user.username, ipAddress)
        return issueTokenPair(AuthPrincipal(user.username, user.roleList(), user.customerScope))
    }

    @Transactional(noRollbackFor = [InvalidCredentialsException::class])
    fun refresh(rawRefreshToken: String?, ipAddress: String = "unknown"): AuthTokensResult {
        if (rawRefreshToken.isNullOrBlank()) {
            throw InvalidCredentialsException("Refresh token missing")
        }

        val hash = sha256Hex(rawRefreshToken)
        val stored = refreshTokenRepository.findByTokenHash(hash)
            ?: throw InvalidCredentialsException("Invalid refresh token")

        if (stored.revoked) {
            val activeTokens = refreshTokenRepository.findAllByUsernameAndRevokedFalse(stored.username)
            activeTokens.forEach { it.revoked = true }
            refreshTokenRepository.saveAll(activeTokens)
            securityAuditService.record(
                "TOKEN_REUSE_REVOKED",
                stored.username,
                stored.username,
                ipAddress,
                "Revoked ${activeTokens.size} active sessions after refresh token reuse"
            )
            throw InvalidCredentialsException("Refresh token reuse detected; all sessions revoked")
        }

        if (stored.expiresAt.isBefore(Instant.now())) {
            stored.revoked = true
            refreshTokenRepository.save(stored)
            throw InvalidCredentialsException("Refresh token expired")
        }

        val user = appUserRepository.findByUsernameIgnoreCase(stored.username)
            ?.takeIf { it.active }
            ?: throw InvalidCredentialsException("User no longer active")

        stored.revoked = true
        refreshTokenRepository.save(stored)

        return issueTokenPair(AuthPrincipal(user.username, user.roleList(), user.customerScope))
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

    @Scheduled(cron = "0 0 * * * *")
    @Transactional
    fun purgeExpiredRefreshTokens() {
        val cutoff = Instant.now().minus(1, ChronoUnit.DAYS)
        refreshTokenRepository.deleteExpiredBefore(cutoff)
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
