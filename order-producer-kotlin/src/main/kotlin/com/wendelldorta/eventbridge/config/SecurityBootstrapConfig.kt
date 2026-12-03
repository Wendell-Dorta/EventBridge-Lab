package com.wendelldorta.eventbridge.config

import com.wendelldorta.eventbridge.domain.AppUser
import com.wendelldorta.eventbridge.repository.AppUserRepository
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Value
import org.springframework.boot.ApplicationArguments
import org.springframework.boot.ApplicationRunner
import org.springframework.core.env.Environment
import org.springframework.security.crypto.password.PasswordEncoder
import org.springframework.stereotype.Component
import java.time.Instant

@Component
class SecurityBootstrapConfig(
    private val environment: Environment,
    private val userRepository: AppUserRepository,
    private val passwordEncoder: PasswordEncoder,
    @Value("\${app.security.jwt-secret}") private val jwtSecret: String,
    @Value("\${app.security.bootstrap-admin-username:admin}") private val adminUsername: String,
    @Value("\${app.security.bootstrap-admin-email:admin@eventbridge.local}") private val adminEmail: String,
    @Value("\${app.security.bootstrap-admin-password:}") private val adminPassword: String
) : ApplicationRunner {

    private val log = LoggerFactory.getLogger(javaClass)

    companion object {
        private const val DEV_DEFAULT_SECRET = "EventBridgeLabDevSecretKeyChangeInProd32Chars!"
    }

    override fun run(args: ApplicationArguments) {
        val isProd = environment.activeProfiles.any { it.equals("prod", ignoreCase = true) }
        if (isProd && (jwtSecret == DEV_DEFAULT_SECRET || jwtSecret.length < 32)) {
            throw IllegalStateException("JWT_SECRET must be set to a strong >=32 char secret in prod profile")
        }

        val hasAdmin = userRepository.findAll().any { it.roleList().contains("ADMIN") }
        if (!hasAdmin && adminPassword.isNotBlank()) {
            val admin = AppUser(
                username = adminUsername.trim().lowercase(),
                email = adminEmail.trim().lowercase(),
                passwordHash = passwordEncoder.encode(adminPassword),
                roles = "ADMIN",
                customerScope = "*",
                active = true,
                lgpdConsentAt = Instant.now()
            )
            userRepository.save(admin)
            log.info("Bootstrapped initial ADMIN user username={}", admin.username)
        }
    }
}
