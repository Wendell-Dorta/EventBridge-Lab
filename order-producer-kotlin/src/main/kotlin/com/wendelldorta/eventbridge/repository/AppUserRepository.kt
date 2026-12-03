package com.wendelldorta.eventbridge.repository

import com.wendelldorta.eventbridge.domain.AppUser
import org.springframework.data.jpa.repository.JpaRepository
import java.util.UUID

interface AppUserRepository : JpaRepository<AppUser, UUID> {
    fun findByUsernameIgnoreCase(username: String): AppUser?
    fun existsByUsernameIgnoreCase(username: String): Boolean
    fun existsByEmailIgnoreCase(email: String): Boolean
}
