package com.wendelldorta.eventbridge.security

import io.micrometer.core.instrument.Counter
import io.micrometer.core.instrument.MeterRegistry
import jakarta.servlet.FilterChain
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.springframework.beans.factory.annotation.Value
import org.springframework.http.MediaType
import org.springframework.stereotype.Component
import org.springframework.web.filter.OncePerRequestFilter
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

@Component
class RateLimitFilter(
    meterRegistry: MeterRegistry,
    @Value("\${app.security.rate-limit-enabled:true}") private val enabled: Boolean
) : OncePerRequestFilter() {

    private data class WindowBucket(
        val windowStartEpochSec: Long,
        val count: AtomicInteger = AtomicInteger(0)
    )

    private val buckets = ConcurrentHashMap<String, WindowBucket>()

    private val blockedCounter: Counter = Counter.builder("eventbridge_rate_limit_blocked_total")
        .description("Total requests blocked by API rate limiter")
        .register(meterRegistry)

    override fun shouldNotFilter(request: HttpServletRequest): Boolean {
        if (!enabled) return true
        val path = request.requestURI
        return path.startsWith("/actuator/")
    }

    override fun doFilterInternal(
        request: HttpServletRequest,
        response: HttpServletResponse,
        filterChain: FilterChain
    ) {
        val isLogin = request.requestURI == "/api/v1/auth/login" && request.method.equals("POST", ignoreCase = true)
        val limit = if (isLogin) 10 else 60
        val scope = if (isLogin) "login" else "api"
        val clientIp = resolveClientIp(request)
        val key = "$scope:$clientIp"

        val nowSec = Instant.now().epochSecond
        val bucket = buckets.compute(key) { _, existing ->
            if (existing == null || nowSec - existing.windowStartEpochSec >= 60) {
                WindowBucket(nowSec)
            } else {
                existing
            }
        }!!

        if (bucket.count.incrementAndGet() > limit) {
            blockedCounter.increment()
            response.status = 429
            response.contentType = MediaType.APPLICATION_PROBLEM_JSON_VALUE
            response.setHeader("Retry-After", "60")
            response.writer.write(
                """{"type":"https://eventbridge.local/errors/rate-limit","title":"Too Many Requests","status":429,"detail":"Rate limit exceeded ($limit req/min). Try again later."}"""
            )
            return
        }

        filterChain.doFilter(request, response)
    }

    private fun resolveClientIp(request: HttpServletRequest): String {
        val forwarded = request.getHeader("X-Forwarded-For")
        if (!forwarded.isNullOrBlank()) {
            return forwarded.split(",").first().trim()
        }
        return request.remoteAddr ?: "unknown"
    }
}
