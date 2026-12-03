package com.wendelldorta.eventbridge.controller

import com.wendelldorta.eventbridge.domain.AppUser
import com.wendelldorta.eventbridge.repository.AppUserRepository
import com.wendelldorta.eventbridge.repository.OrderRepository
import com.wendelldorta.eventbridge.repository.OutboxEventRepository
import com.wendelldorta.eventbridge.repository.RefreshTokenRepository
import com.wendelldorta.eventbridge.repository.SecurityAuditLogRepository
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
import org.springframework.security.crypto.password.PasswordEncoder
import org.springframework.test.context.ActiveProfiles
import org.springframework.test.context.bean.override.mockito.MockitoBean
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.delete
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.patch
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

    @Autowired
    private lateinit var appUserRepository: AppUserRepository

    @Autowired
    private lateinit var securityAuditLogRepository: SecurityAuditLogRepository

    @Autowired
    private lateinit var passwordEncoder: PasswordEncoder

    @MockitoBean
    private lateinit var rabbitTemplate: RabbitTemplate

    @BeforeEach
    fun cleanDatabase() {
        outboxEventRepository.deleteAll()
        orderRepository.deleteAll()
        refreshTokenRepository.deleteAll()
        securityAuditLogRepository.deleteAll()
        appUserRepository.deleteAll()

        appUserRepository.save(
            AppUser(
                username = "admin",
                email = "admin@eventbridge.local",
                passwordHash = passwordEncoder.encode("Admin@Test123!"),
                roles = "ADMIN",
                customerScope = "*",
                active = true
            )
        )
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
    fun `should register operator with strong password and LGPD consent while rejecting weak input`() {
        // Weak password & missing LGPD consent -> 400
        mockMvc.post("/api/v1/auth/register") {
            contentType = MediaType.APPLICATION_JSON
            content = """{"username":"joao","email":"joao@test.com","password":"123","lgpdConsentAccepted":false}"""
        }.andExpect {
            status { isBadRequest() }
            jsonPath("$.errors.password") { exists() }
            jsonPath("$.errors.lgpdConsentAccepted") { exists() }
        }

        // Valid self-registration -> 201 with OPERATOR role and cust-<username> scope
        mockMvc.post("/api/v1/auth/register") {
            contentType = MediaType.APPLICATION_JSON
            content = """{"username":"maria.silva","email":"maria@test.com","password":"Strong@Pass123","lgpdConsentAccepted":true}"""
        }.andExpect {
            status { isCreated() }
            jsonPath("$.username") { value("maria.silva") }
            jsonPath("$.roles[0]") { value("OPERATOR") }
            jsonPath("$.customerScope") { value("cust-maria.silva") }
        }
    }

    @Test
    fun `should lock account after 5 failed login attempts and allow admin unlock`() {
        mockMvc.post("/api/v1/auth/register") {
            contentType = MediaType.APPLICATION_JSON
            content = """{"username":"op.lock","email":"oplock@test.com","password":"Strong@Pass123","lgpdConsentAccepted":true}"""
        }.andExpect { status { isCreated() } }

        repeat(4) {
            mockMvc.post("/api/v1/auth/login") {
                contentType = MediaType.APPLICATION_JSON
                content = """{"username":"op.lock","password":"WrongPassword1!"}"""
            }.andExpect { status { isUnauthorized() } }
        }

        // 5th failed attempt triggers 423 Locked
        mockMvc.post("/api/v1/auth/login") {
            contentType = MediaType.APPLICATION_JSON
            content = """{"username":"op.lock","password":"WrongPassword1!"}"""
        }.andExpect {
            status { isLocked() }
            jsonPath("$.title") { value("Account Locked") }
        }

        // Admin unlocks user
        val admin = loginAs("admin", "Admin@Test123!")
        val lockedUser = appUserRepository.findByUsernameIgnoreCase("op.lock")!!

        mockMvc.patch("/api/v1/admin/users/${lockedUser.id}") {
            cookie(admin.accessCookie, admin.xsrfCookie)
            header("X-XSRF-TOKEN", admin.xsrfCookie.value)
            contentType = MediaType.APPLICATION_JSON
            content = """{"unlock":true}"""
        }.andExpect {
            status { isOk() }
            jsonPath("$.failedLoginAttempts") { value(0) }
        }

        loginAs("op.lock", "Strong@Pass123")
    }

    @Test
    fun `should enforce CSRF, create idempotently, paginate orders, and cancel order`() {
        val session = loginAs("admin", "Admin@Test123!")
        val body = """
            {
              "customerId": "cust-integration-01",
              "amount": 350.50,
              "currency": "BRL"
            }
        """.trimIndent()

        // Missing X-XSRF-TOKEN -> 403 Forbidden
        mockMvc.post("/api/v1/orders") {
            cookie(session.accessCookie, session.xsrfCookie)
            contentType = MediaType.APPLICATION_JSON
            content = body
        }.andExpect { status { isForbidden() } }

        // Create order -> 201 Created
        val createResult = mockMvc.post("/api/v1/orders") {
            cookie(session.accessCookie, session.xsrfCookie)
            header("X-XSRF-TOKEN", session.xsrfCookie.value)
            header("Idempotency-Key", "req-it-001")
            contentType = MediaType.APPLICATION_JSON
            content = body
        }.andExpect {
            status { isCreated() }
            jsonPath("$.customerId") { value("cust-integration-01") }
            jsonPath("$.status") { value("CREATED") }
        }.andReturn()

        // Duplicate Idempotency-Key -> 200 OK without duplicating outbox
        mockMvc.post("/api/v1/orders") {
            cookie(session.accessCookie, session.xsrfCookie)
            header("X-XSRF-TOKEN", session.xsrfCookie.value)
            header("Idempotency-Key", "req-it-001")
            contentType = MediaType.APPLICATION_JSON
            content = body
        }.andExpect { status { isOk() } }

        assertEquals(1, orderRepository.count())
        assertEquals(1, outboxEventRepository.count())

        // Paginated GET /orders
        mockMvc.get("/api/v1/orders?page=0&size=10&search=cust-integration") {
            cookie(session.accessCookie)
        }.andExpect {
            status { isOk() }
            jsonPath("$.totalElements") { value(1) }
            jsonPath("$.items[0].customerId") { value("cust-integration-01") }
        }

        // Cancel order -> status CANCELLED + second outbox event (order.cancelled)
        val createdOrderId = orderRepository.findAll().first().id
        mockMvc.post("/api/v1/orders/$createdOrderId/cancel") {
            cookie(session.accessCookie, session.xsrfCookie)
            header("X-XSRF-TOKEN", session.xsrfCookie.value)
        }.andExpect {
            status { isOk() }
            jsonPath("$.status") { value("CANCELLED") }
        }

        assertEquals(2, outboxEventRepository.count())

        mockMvc.get("/api/v1/outbox/stats") {
            cookie(session.accessCookie)
        }.andExpect {
            status { isOk() }
            jsonPath("$.pending") { value(2) }
        }
    }

    @Test
    fun `should reject XSS payload in customerId with 400 validation error`() {
        val session = loginAs("admin", "Admin@Test123!")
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
        mockMvc.post("/api/v1/auth/register") {
            contentType = MediaType.APPLICATION_JSON
            content = """{"username":"op1","email":"op1@test.com","password":"Strong@Pass123","lgpdConsentAccepted":true}"""
        }.andExpect { status { isCreated() } }

        val operator = loginAs("op1", "Strong@Pass123")

        // ABAC blocks order outside cust-op1
        mockMvc.post("/api/v1/orders") {
            cookie(operator.accessCookie, operator.xsrfCookie)
            header("X-XSRF-TOKEN", operator.xsrfCookie.value)
            contentType = MediaType.APPLICATION_JSON
            content = """{"customerId":"cust-other-99","amount":99.00,"currency":"BRL"}"""
        }.andExpect { status { isForbidden() } }

        // ABAC allows order inside cust-op1
        mockMvc.post("/api/v1/orders") {
            cookie(operator.accessCookie, operator.xsrfCookie)
            header("X-XSRF-TOKEN", operator.xsrfCookie.value)
            contentType = MediaType.APPLICATION_JSON
            content = """{"customerId":"cust-op1","amount":99.00,"currency":"BRL"}"""
        }.andExpect { status { isCreated() } }

        // RBAC blocks outbox stats & admin endpoints
        mockMvc.get("/api/v1/outbox/stats") { cookie(operator.accessCookie) }
            .andExpect { status { isForbidden() } }
        mockMvc.get("/api/v1/admin/users") { cookie(operator.accessCookie) }
            .andExpect { status { isForbidden() } }

        // LGPD portability works for authenticated operator
        mockMvc.get("/api/v1/privacy/my-data") { cookie(operator.accessCookie) }
            .andExpect {
                status { isOk() }
                jsonPath("$.username") { value("op1") }
                jsonPath("$.orders.length()") { value(1) }
            }
    }

    @Test
    fun `should rotate refresh token and block reuse of rotated token`() {
        val session = loginAs("admin", "Admin@Test123!")

        val refreshResult = mockMvc.post("/api/v1/auth/refresh") {
            cookie(session.refreshCookie)
        }.andExpect {
            status { isOk() }
            jsonPath("$.username") { value("admin") }
        }.andReturn()

        val newRefreshCookie = refreshResult.response.getCookie("eb_refresh_token")
        assertNotNull(newRefreshCookie)

        mockMvc.post("/api/v1/auth/refresh") {
            cookie(session.refreshCookie)
        }.andExpect { status { isUnauthorized() } }

        mockMvc.post("/api/v1/auth/refresh") {
            cookie(newRefreshCookie!!)
        }.andExpect { status { isUnauthorized() } }
    }

    @Test
    fun `should anonymize customer records and expose security audit events for admin`() {
        val session = loginAs("admin", "Admin@Test123!")

        mockMvc.post("/api/v1/orders") {
            cookie(session.accessCookie, session.xsrfCookie)
            header("X-XSRF-TOKEN", session.xsrfCookie.value)
            contentType = MediaType.APPLICATION_JSON
            content = """{"customerId":"cust-lgpd-01","amount":150.00,"currency":"BRL"}"""
        }.andExpect { status { isCreated() } }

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

        mockMvc.get("/api/v1/admin/security-events") {
            cookie(session.accessCookie)
        }.andExpect {
            status { isOk() }
            jsonPath("$.totalElements") { exists() }
        }
    }
}
