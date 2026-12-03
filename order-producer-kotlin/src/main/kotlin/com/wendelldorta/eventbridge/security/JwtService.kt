package com.wendelldorta.eventbridge.security

import io.jsonwebtoken.Jwts
import io.jsonwebtoken.security.Keys
import org.springframework.beans.factory.annotation.Value
import org.springframework.stereotype.Service
import java.nio.charset.StandardCharsets
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.Date
import javax.crypto.SecretKey

@Service
class JwtService(
    @Value("\${app.security.jwt-secret}") rawSecret: String,
    @Value("\${app.security.access-token-minutes:15}") private val accessTokenMinutes: Long
) {
    private val key: SecretKey = Keys.hmacShaKeyFor(
        rawSecret.padEnd(32, '_').toByteArray(StandardCharsets.UTF_8)
    )

    fun generateAccessToken(principal: AuthPrincipal): String {
        val now = Instant.now()
        val expiration = now.plus(accessTokenMinutes, ChronoUnit.MINUTES)

        return Jwts.builder()
            .issuer("eventbridge-lab")
            .subject(principal.username)
            .claim("roles", principal.roles)
            .claim("customerScope", principal.customerScope)
            .issuedAt(Date.from(now))
            .expiration(Date.from(expiration))
            .signWith(key, Jwts.SIG.HS256)
            .compact()
    }

    fun parseAccessToken(token: String): AuthPrincipal? = runCatching {
        val claims = Jwts.parser()
            .verifyWith(key)
            .requireIssuer("eventbridge-lab")
            .build()
            .parseSignedClaims(token)
            .payload

        val username = claims.subject ?: return@runCatching null
        @Suppress("UNCHECKED_CAST")
        val roles = (claims["roles"] as? List<*>)?.mapNotNull { it?.toString() } ?: emptyList()
        val customerScope = claims["customerScope"]?.toString() ?: ""

        AuthPrincipal(username = username, roles = roles, customerScope = customerScope)
    }.getOrNull()
}
