package com.wendelldorta.eventbridge.security

import io.micrometer.core.instrument.simple.SimpleMeterRegistry
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.springframework.mock.web.MockFilterChain
import org.springframework.mock.web.MockHttpServletRequest
import org.springframework.mock.web.MockHttpServletResponse

class RateLimitFilterTest {

    @Test
    fun `should return 429 Too Many Requests after exceeding login rate limit`() {
        val filter = RateLimitFilter(SimpleMeterRegistry(), enabled = true)

        repeat(10) {
            val req = MockHttpServletRequest("POST", "/api/v1/auth/login").apply {
                remoteAddr = "10.0.0.42"
            }
            val res = MockHttpServletResponse()
            filter.doFilter(req, res, MockFilterChain())
            assertEquals(200, res.status)
        }

        val blockedReq = MockHttpServletRequest("POST", "/api/v1/auth/login").apply {
            remoteAddr = "10.0.0.42"
        }
        val blockedRes = MockHttpServletResponse()
        filter.doFilter(blockedReq, blockedRes, MockFilterChain())

        assertEquals(429, blockedRes.status)
        assertEquals("60", blockedRes.getHeader("Retry-After"))
    }

    @Test
    fun `should prioritize X-Real-IP over spoofed X-Forwarded-For header`() {
        val filter = RateLimitFilter(SimpleMeterRegistry(), enabled = true)

        repeat(10) { attempt ->
            val req = MockHttpServletRequest("POST", "/api/v1/auth/login").apply {
                addHeader("X-Real-IP", "198.51.100.77")
                addHeader("X-Forwarded-For", "1.1.1.$attempt, 198.51.100.77")
            }
            val res = MockHttpServletResponse()
            filter.doFilter(req, res, MockFilterChain())
            assertEquals(200, res.status)
        }

        val spoofedNext = MockHttpServletRequest("POST", "/api/v1/auth/login").apply {
            addHeader("X-Real-IP", "198.51.100.77")
            addHeader("X-Forwarded-For", "9.9.9.9")
        }
        val blockedRes = MockHttpServletResponse()
        filter.doFilter(spoofedNext, blockedRes, MockFilterChain())

        assertEquals(429, blockedRes.status)
    }
}
