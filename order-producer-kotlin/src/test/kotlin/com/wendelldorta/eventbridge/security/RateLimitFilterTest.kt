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
}
