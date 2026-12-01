package com.wendelldorta.eventbridge.domain

enum class OutboxStatus {
    PENDING,
    PUBLISHED,
    FAILED
}
