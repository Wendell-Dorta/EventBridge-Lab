package com.wendelldorta.eventbridge.dto

import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.Pattern
import jakarta.validation.constraints.Positive
import jakarta.validation.constraints.Size
import java.math.BigDecimal

data class CreateOrderRequest(
    @field:NotBlank(message = "customerId is required")
    @field:Size(max = 100, message = "customerId must be at most 100 characters")
    val customerId: String,

    @field:Positive(message = "amount must be greater than zero")
    val amount: BigDecimal,

    @field:NotBlank(message = "currency is required")
    @field:Pattern(regexp = "^[A-Z]{3}$", message = "currency must be a 3-letter uppercase ISO code (e.g. BRL, USD)")
    val currency: String = "BRL"
)
