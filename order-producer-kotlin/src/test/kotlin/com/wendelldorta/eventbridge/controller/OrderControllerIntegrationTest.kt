package com.wendelldorta.eventbridge.controller

import com.wendelldorta.eventbridge.repository.OrderRepository
import com.wendelldorta.eventbridge.repository.OutboxEventRepository
import org.junit.jupiter.api.Assertions.assertEquals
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

    @MockitoBean
    private lateinit var rabbitTemplate: RabbitTemplate

    @BeforeEach
    fun cleanDatabase() {
        outboxEventRepository.deleteAll()
        orderRepository.deleteAll()
    }

    @Test
    fun `should create order and return 200 idempotently on duplicate key without duplicating outbox`() {
        val body = """
            {
              "customerId": "cust-integration-01",
              "amount": 350.50,
              "currency": "BRL"
            }
        """.trimIndent()

        mockMvc.post("/api/v1/orders") {
            header("Idempotency-Key", "req-it-001")
            contentType = MediaType.APPLICATION_JSON
            content = body
        }.andExpect {
            status { isCreated() }
            jsonPath("$.customerId") { value("cust-integration-01") }
            jsonPath("$.idempotencyKey") { value("req-it-001") }
        }

        mockMvc.post("/api/v1/orders") {
            header("Idempotency-Key", "req-it-001")
            contentType = MediaType.APPLICATION_JSON
            content = body
        }.andExpect {
            status { isOk() }
            jsonPath("$.idempotencyKey") { value("req-it-001") }
        }

        assertEquals(1, orderRepository.count())
        assertEquals(1, outboxEventRepository.count())

        mockMvc.get("/api/v1/outbox/stats")
            .andExpect {
                status { isOk() }
                jsonPath("$.pending") { value(1) }
                jsonPath("$.published") { value(0) }
                jsonPath("$.failed") { value(0) }
            }
    }

    @Test
    fun `should return 400 ProblemDetail when request validation fails`() {
        val invalidBody = """
            {
              "customerId": "",
              "amount": -10,
              "currency": "invalid"
            }
        """.trimIndent()

        mockMvc.post("/api/v1/orders") {
            contentType = MediaType.APPLICATION_JSON
            content = invalidBody
        }.andExpect {
            status { isBadRequest() }
            jsonPath("$.title") { value("Validation Error") }
            jsonPath("$.errors.customerId") { exists() }
            jsonPath("$.errors.amount") { exists() }
            jsonPath("$.errors.currency") { exists() }
        }
    }
}
