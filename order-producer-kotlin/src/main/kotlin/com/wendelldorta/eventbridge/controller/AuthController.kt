package com.wendelldorta.eventbridge.controller

import com.wendelldorta.eventbridge.security.AuthPrincipal
import com.wendelldorta.eventbridge.security.JwtCookieAuthFilter
import com.wendelldorta.eventbridge.security.LoginRequest
import com.wendelldorta.eventbridge.security.RegisterRequest
import com.wendelldorta.eventbridge.security.UserProfileResponse
import com.wendelldorta.eventbridge.service.AuthService
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import jakarta.validation.Valid
import org.springframework.beans.factory.annotation.Value
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseCookie
import org.springframework.http.ResponseEntity
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.security.web.csrf.CsrfToken
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController
import java.time.Duration

@RestController
@RequestMapping("/api/v1/auth")
@Tag(name = "Auth", description = "Autenticação por JWT em cookie HttpOnly, cadastro, rotação de refresh token e CSRF")
class AuthController(
    private val authService: AuthService,
    @Value("\${app.security.access-token-minutes:15}") private val accessTokenMinutes: Long,
    @Value("\${app.security.refresh-token-days:7}") private val refreshTokenDays: Long,
    @Value("\${app.security.cookie-secure:false}") private val cookieSecure: Boolean
) {
    companion object {
        const val REFRESH_COOKIE_NAME = "eb_refresh_token"
    }

    @GetMapping("/csrf")
    @Operation(summary = "Inicializa o cookie XSRF-TOKEN")
    fun csrf(csrfToken: CsrfToken?): ResponseEntity<Map<String, String>> =
        ResponseEntity.ok(mapOf("token" to (csrfToken?.token ?: "")))

    @PostMapping("/register")
    @Operation(summary = "Registra novo usuário OPERATOR com política de senha forte e consentimento LGPD")
    fun register(
        @Valid @RequestBody request: RegisterRequest,
        csrfToken: CsrfToken?,
        httpRequest: HttpServletRequest,
        response: HttpServletResponse
    ): ResponseEntity<UserProfileResponse> {
        csrfToken?.token
        val result = authService.register(request, resolveIp(httpRequest))
        writeAuthCookies(response, result.accessToken, result.refreshToken)
        return ResponseEntity.status(HttpStatus.CREATED).body(
            UserProfileResponse(
                username = result.principal.username,
                roles = result.principal.roles,
                customerScope = result.principal.customerScope
            )
        )
    }

    @PostMapping("/login")
    @Operation(summary = "Autentica o usuário e emite cookies HttpOnly (access + refresh)")
    fun login(
        @Valid @RequestBody request: LoginRequest,
        csrfToken: CsrfToken?,
        httpRequest: HttpServletRequest,
        response: HttpServletResponse
    ): ResponseEntity<UserProfileResponse> {
        csrfToken?.token
        val result = authService.login(request.username, request.password, resolveIp(httpRequest))
        writeAuthCookies(response, result.accessToken, result.refreshToken)
        return ResponseEntity.ok(
            UserProfileResponse(
                username = result.principal.username,
                roles = result.principal.roles,
                customerScope = result.principal.customerScope
            )
        )
    }

    @PostMapping("/refresh")
    @Operation(summary = "Rotaciona o refresh token e renova o access token")
    fun refresh(
        request: HttpServletRequest,
        csrfToken: CsrfToken?,
        response: HttpServletResponse
    ): ResponseEntity<UserProfileResponse> {
        csrfToken?.token
        val rawRefresh = request.cookies?.firstOrNull { it.name == REFRESH_COOKIE_NAME }?.value
        val result = authService.refresh(rawRefresh, resolveIp(request))
        writeAuthCookies(response, result.accessToken, result.refreshToken)
        return ResponseEntity.ok(
            UserProfileResponse(
                username = result.principal.username,
                roles = result.principal.roles,
                customerScope = result.principal.customerScope
            )
        )
    }

    @PostMapping("/logout")
    @Operation(summary = "Revoga o refresh token e limpa os cookies de sessão")
    fun logout(request: HttpServletRequest, response: HttpServletResponse): ResponseEntity<Void> {
        val rawRefresh = request.cookies?.firstOrNull { it.name == REFRESH_COOKIE_NAME }?.value
        authService.logout(rawRefresh)
        clearAuthCookies(response)
        return ResponseEntity.noContent().build()
    }

    @GetMapping("/me")
    @Operation(summary = "Retorna o perfil autenticado atual")
    fun me(@AuthenticationPrincipal principal: AuthPrincipal): ResponseEntity<UserProfileResponse> =
        ResponseEntity.ok(
            UserProfileResponse(
                username = principal.username,
                roles = principal.roles,
                customerScope = principal.customerScope
            )
        )

    private fun resolveIp(request: HttpServletRequest): String =
        request.getHeader("X-Forwarded-For")?.split(",")?.firstOrNull()?.trim()
            ?: request.remoteAddr
            ?: "unknown"

    private fun writeAuthCookies(response: HttpServletResponse, accessToken: String, refreshToken: String) {
        val accessCookie = ResponseCookie.from(JwtCookieAuthFilter.ACCESS_COOKIE_NAME, accessToken)
            .httpOnly(true)
            .secure(cookieSecure)
            .sameSite("Strict")
            .path("/")
            .maxAge(Duration.ofMinutes(accessTokenMinutes))
            .build()

        val refreshCookie = ResponseCookie.from(REFRESH_COOKIE_NAME, refreshToken)
            .httpOnly(true)
            .secure(cookieSecure)
            .sameSite("Strict")
            .path("/api/v1/auth")
            .maxAge(Duration.ofDays(refreshTokenDays))
            .build()

        response.addHeader(HttpHeaders.SET_COOKIE, accessCookie.toString())
        response.addHeader(HttpHeaders.SET_COOKIE, refreshCookie.toString())
    }

    private fun clearAuthCookies(response: HttpServletResponse) {
        val accessCookie = ResponseCookie.from(JwtCookieAuthFilter.ACCESS_COOKIE_NAME, "")
            .httpOnly(true)
            .secure(cookieSecure)
            .sameSite("Strict")
            .path("/")
            .maxAge(0)
            .build()

        val refreshCookie = ResponseCookie.from(REFRESH_COOKIE_NAME, "")
            .httpOnly(true)
            .secure(cookieSecure)
            .sameSite("Strict")
            .path("/api/v1/auth")
            .maxAge(0)
            .build()

        response.addHeader(HttpHeaders.SET_COOKIE, accessCookie.toString())
        response.addHeader(HttpHeaders.SET_COOKIE, refreshCookie.toString())
    }
}
