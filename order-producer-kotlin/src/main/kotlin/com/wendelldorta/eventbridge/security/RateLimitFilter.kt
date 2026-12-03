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

    companion object {
        private const val WINDOW_SECONDS = 60L
        private const val MAX_BUCKETS = 10_000
    }

    private class SlidingWindowBucket(
        @Volatile var windowStartSec: Long,
        @Volatile var prevCount: Int = 0,
        var currCount: Int = 0
    ) {
        @Synchronized
        fun tryAcquire(nowSec: Long, limit: Int): Boolean {
            val currentWindowStart = (nowSec / WINDOW_SECONDS) * WINDOW_SECONDS
            val elapsedInWindow = (nowSec - currentWindowStart).coerceIn(0L, WINDOW_SECONDS - 1L)

            if (currentWindowStart > windowStartSec) {
                val windowsSkipped = (currentWindowStart - windowStartSec) / WINDOW_SECONDS
                prevCount = if (windowsSkipped == 1L) currCount else 0
                currCount = 0
                windowStartSec = currentWindowStart
            }

            val prevWeight = (WINDOW_SECONDS - elapsedInWindow).toDouble() / WINDOW_SECONDS.toDouble()
            val estimatedCount = prevCount * prevWeight + currCount
            if (estimatedCount + 1.0 > limit) {
                return false
            }

            currCount += 1
            return true
        }
    }

    private val buckets = ConcurrentHashMap<String, SlidingWindowBucket>()
    private val requestSequence = AtomicInteger(0)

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

        evictStaleBucketsIfNeeded(nowSec)

        val bucket = buckets.computeIfAbsent(key) {
            SlidingWindowBucket((nowSec / WINDOW_SECONDS) * WINDOW_SECONDS)
        }

        if (!bucket.tryAcquire(nowSec, limit)) {
            blockedCounter.increment()
            response.status = 429
            response.contentType = MediaType.APPLICATION_PROBLEM_JSON_VALUE
            response.setHeader("Retry-After", WINDOW_SECONDS.toString())
            response.writer.write(
                """{"type":"https://eventbridge.local/errors/rate-limit","title":"Too Many Requests","status":429,"detail":"Rate limit exceeded ($limit req/min). Try again later."}"""
            )
            return
        }

        filterChain.doFilter(request, response)
    }

    internal fun bucketCount(): Int = buckets.size

    private fun evictStaleBucketsIfNeeded(nowSec: Long) {
        val seq = requestSequence.incrementAndGet()
        if (seq % 256 != 0 && buckets.size <= MAX_BUCKETS) return

        val cutoff = nowSec - (WINDOW_SECONDS * 2)
        buckets.entries.removeIf { it.value.windowStartSec < cutoff }

        if (buckets.size > MAX_BUCKETS) {
            val overflow = buckets.size - MAX_BUCKETS
            val iter = buckets.keys.iterator()
            var removed = 0
            while (iter.hasNext() && removed < overflow) {
                iter.next()
                iter.remove()
                removed++
            }
        }
    }

    private fun resolveClientIp(request: HttpServletRequest): String {
        val realIp = request.getHeader("X-Real-IP")?.trim()
        if (!realIp.isNullOrBlank()) {
            return realIp
        }
        val forwarded = request.getHeader("X-Forwarded-For")
        if (!forwarded.isNullOrBlank()) {
            return forwarded.split(",").last().trim()
        }
        return request.remoteAddr ?: "unknown"
    }
}
