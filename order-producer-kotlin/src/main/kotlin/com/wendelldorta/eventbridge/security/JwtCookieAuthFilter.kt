package com.wendelldorta.eventbridge.security

import jakarta.servlet.FilterChain
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken
import org.springframework.security.core.authority.SimpleGrantedAuthority
import org.springframework.security.core.context.SecurityContextHolder
import org.springframework.stereotype.Component
import org.springframework.web.filter.OncePerRequestFilter

@Component
class JwtCookieAuthFilter(
    private val jwtService: JwtService
) : OncePerRequestFilter() {

    companion object {
        const val ACCESS_COOKIE_NAME = "eb_access_token"
    }

    override fun doFilterInternal(
        request: HttpServletRequest,
        response: HttpServletResponse,
        filterChain: FilterChain
    ) {
        if (SecurityContextHolder.getContext().authentication == null) {
            val token = extractToken(request)
            if (!token.isNullOrBlank()) {
                val principal = jwtService.parseAccessToken(token)
                if (principal != null) {
                    val authorities = principal.roles.map { SimpleGrantedAuthority("ROLE_$it") }
                    val auth = UsernamePasswordAuthenticationToken(principal, null, authorities)
                    SecurityContextHolder.getContext().authentication = auth
                }
            }
        }
        filterChain.doFilter(request, response)
    }

    private fun extractToken(request: HttpServletRequest): String? {
        val cookieToken = request.cookies?.firstOrNull { it.name == ACCESS_COOKIE_NAME }?.value
        if (!cookieToken.isNullOrBlank()) return cookieToken

        val header = request.getHeader("Authorization")
        if (!header.isNullOrBlank() && header.startsWith("Bearer ", ignoreCase = true)) {
            return header.substring(7).trim()
        }
        return null
    }
}
