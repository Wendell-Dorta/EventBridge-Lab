package com.wendelldorta.eventbridge.controller

import com.wendelldorta.eventbridge.repository.OrderRepository
import com.wendelldorta.eventbridge.repository.OutboxEventRepository
import com.wendelldorta.eventbridge.repository.RefreshTokenRepository
import jakarta.servlet.http.Cookie
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.amqp.rabbit.core.RabbitTemplate
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.http.MediaType
import org.springframework.test.context.ActiveProfiles
import org.springframework.test.context.bean.override.mockito.MockitoBean
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.delete
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.post

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class OrderControllerIntegrationTest {

    @Autowired
    private lateinit var mockMvc: MockMvc

    @Autowired
    private lateinit var orderRepository: OrderRepository

    @Autowired
    private lateinit var outboxEventRepository: OutboxEventRepository

    @Autowired
    private lateinit var refreshTokenRepository: RefreshTokenRepository

    @MockitoBean
    private lateinit var rabbitTemplate: RabbitTemplate

    @BeforeEach
    fun cleanDatabase() {
        outboxEventRepository.deleteAll()
        orderRepository.deleteAll()
        refreshTokenRepository.deleteAll()
    }

    private data class AuthSession(
        val accessCookie: Cookie,
        val refreshCookie: Cookie,
        val xsrfCookie: Cookie
    )

    private fun loginAs(username: String, password: String): AuthSession {
        val result = mockMvc.post("/api/v1/auth/login") {
            contentType = MediaType.APPLICATION_JSON
            content = """{"username":"$username","password":"$password"}"""
        }.andExpect {
            status { isOk() }
            jsonPath("$.username") { value(username) }
        }.andReturn()

        val accessCookie = result.response.getCookie("eb_access_token")
        val refreshCookie = result.response.getCookie("eb_refresh_token")
        val xsrfCookie = result.response.getCookie("XSRF-TOKEN")
        assertNotNull(accessCookie)
        assertNotNull(refreshCookie)
        assertNotNull(xsrfCookie)
        assertTrue(accessCookie!!.isHttpOnly)
        assertTrue(refreshCookie!!.isHttpOnly)
        return AuthSession(accessCookie, refreshCookie, xsrfCookie!!)
    }

    @Test
    fun `should reject unauthenticated access with 401`() {
        mockMvc.get("/api/v1/orders")
            .andExpect {
                status { isUnauthorized() }
                jsonPath("$.title") { value("Unauthorized") }
            }
    }

    @Test
    fun `should require CSRF token and create order idempotently when authenticated as admin`() {
        val session = loginAs("admin", "Admin@123")
        val body = """
            {
              "customerId": "cust-integration-01",
              "amount": 350.50,
              "currency": "BRL"
            }
        """.trimIndent()

        // Missing X-XSRF-TOKEN header -> 403 Forbidden
        mockMvc.post("/api/v1/orders") {
            cookie(session.accessCookie, session.xsrfCookie)
            contentType = MediaType.APPLICATION_JSON
            content = body
        }.andExpect {
            status { isForbidden() }
        }

        // Valid CSRF + JWT -> 201 Created
        mockMvc.post("/api/v1/orders") {
            cookie(session.accessCookie, session.xsrfCookie)
            header("X-XSRF-TOKEN", session.xsrfCookie.value)
            header("Idempotency-Key", "req-it-001")
            contentType = MediaType.APPLICATION_JSON
            content = body
        }.andExpect {
            status { isCreated() }
            jsonPath("$.customerId") { value("cust-integration-01") }
            jsonPath("$.idempotencyKey") { value("req-it-001") }
        }

        // Duplicate Idempotency-Key -> 200 OK without duplicating outbox
        mockMvc.post("/api/v1/orders") {
            cookie(session.accessCookie, session.xsrfCookie)
            header("X-XSRF-TOKEN", session.xsrfCookie.value)
            header("Idempotency-Key", "req-it-001")
            contentType = MediaType.APPLICATION_JSON
            content = body
        }.andExpect {
            status { isOk() }
            jsonPath("$.idempotencyKey") { value("req-it-001") }
        }

        assertEquals(1, orderRepository.count())
        assertEquals(1, outboxEventRepository.count())

        mockMvc.get("/api/v1/outbox/stats") {
            cookie(session.accessCookie)
        }.andExpect {
            status { isOk() }
            jsonPath("$.pending") { value(1) }
        }
    }

    @Test
    fun `should reject XSS payload in customerId with 400 validation error`() {
        val session = loginAs("admin", "Admin@123")
        val xssBody = """
            {
              "customerId": "<script>alert(1)</script>",
              "amount": 100.00,
              "currency": "BRL"
            }
        """.trimIndent()

        mockMvc.post("/api/v1/orders") {
            cookie(session.accessCookie, session.xsrfCookie)
            header("X-XSRF-TOKEN", session.xsrfCookie.value)
            contentType = MediaType.APPLICATION_JSON
            content = xssBody
        }.andExpect {
            status { isBadRequest() }
            jsonPath("$.title") { value("Validation Error") }
            jsonPath("$.errors.customerId") { exists() }
        }
    }

    @Test
    fun `should enforce ABAC customerScope and RBAC restrictions for operator`() {
        val operator = loginAs("operator", "Operator@123")

        // Operator cannot create order for a different customerId (ABAC -> 403)
        mockMvc.post("/api/v1/orders") {
            cookie(operator.accessCookie, operator.xsrfCookie)
            header("X-XSRF-TOKEN", operator.xsrfCookie.value)
            contentType = MediaType.APPLICATION_JSON
            content = """{"customerId":"cust-other-99","amount":99.00,"currency":"BRL"}"""
        }.andExpect {
            status { isForbidden() }
        }

        // Operator can create order for own scope cust-operator-01
        mockMvc.post("/api/v1/orders") {
            cookie(operator.accessCookie, operator.xsrfCookie)
            header("X-XSRF-TOKEN", operator.xsrfCookie.value)
            contentType = MediaType.APPLICATION_JSON
            content = """{"customerId":"cust-operator-01","amount":99.00,"currency":"BRL"}"""
        }.andExpect {
            status { isCreated() }
        }

        // Operator cannot access outbox stats (RBAC -> 403)
        mockMvc.get("/api/v1/outbox/stats") {
            cookie(operator.accessCookie)
        }.andExpect {
            status { isForbidden() }
        }
    }

    @Test
    fun `should rotate refresh token and block reuse of rotated token`() {
        val session = loginAs("admin", "Admin@123")

        val refreshResult = mockMvc.post("/api/v1/auth/refresh") {
            cookie(session.refreshCookie)
        }.andExpect {
            status { isOk() }
            jsonPath("$.username") { value("admin") }
        }.andReturn()

        val newRefreshCookie = refreshResult.response.getCookie("eb_refresh_token")
        assertNotNull(newRefreshCookie)

        // Reuse old refresh token -> 401 and revokes all active tokens
        mockMvc.post("/api/v1/auth/refresh") {
            cookie(session.refreshCookie)
        }.andExpect {
            status { isUnauthorized() }
        }

        // Even the newly issued token is now revoked due to reuse detection
        mockMvc.post("/api/v1/auth/refresh") {
            cookie(newRefreshCookie!!)
        }.andExpect {
            status { isUnauthorized() }
        }
    }

    @Test
    fun `should anonymize customer records for LGPD compliance`() {
        val session = loginAs("admin", "Admin@123")

        mockMvc.post("/api/v1/orders") {
            cookie(session.accessCookie, session.xsrfCookie)
            header("X-XSRF-TOKEN", session.xsrfCookie.value)
            contentType = MediaType.APPLICATION_JSON
            content = """{"customerId":"cust-lgpd-01","amount":150.00,"currency":"BRL"}"""
        }.andExpect {
            status { isCreated() }
        }

        mockMvc.delete("/api/v1/privacy/customers/cust-lgpd-01") {
            cookie(session.accessCookie, session.xsrfCookie)
            header("X-XSRF-TOKEN", session.xsrfCookie.value)
        }.andExpect {
            status { isOk() }
            jsonPath("$.anonymizedRecords") { value(1) }
        }

        val remaining = orderRepository.findAll()
        assertEquals(1, remaining.size)
        assertTrue(remaining.first().customerId.startsWith("ANON-"))
    }
}
